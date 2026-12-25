import http from 'k6/http'
import { check } from 'k6'
import { Rate, Trend } from 'k6/metrics'

const BASE_URL = __ENV.BASE_URL || 'http://host.docker.internal:8080'
const WITH_FEATURES = __ENV.WITH_FEATURES === 'true'
const FEATURE_VECTORS = WITH_FEATURES
  ? JSON.parse(open('/scripts/sample-features.json')).vectors
  : []
const paymentLatency = new Trend('payment_latency_ms')
const paymentErrors = new Rate('payment_error_rate')

export const options = {
  scenarios: {
    payments: {
      executor: 'ramping-arrival-rate',
      startRate: 1,
      timeUnit: '1s',
      preAllocatedVUs: 10,
      maxVUs: 60,
      stages: [
        { target: 2, duration: '30s' },
        { target: 5, duration: '30s' },
        { target: 10, duration: '30s' },
        { target: 15, duration: '30s' },
      ],
      gracefulStop: '10s',
    },
  },
  summaryTrendStats: ['p(50)', 'p(95)', 'p(99)'],
  thresholds: {
    payment_error_rate: ['rate<0.01'],
    payment_latency_ms: ['p(95)<100', 'p(99)<200'],
  },
}

function requestHeaders(token, idempotencyKey) {
  return {
    headers: {
      Authorization: `Bearer ${token}`,
      'Content-Type': 'application/json',
      'Idempotency-Key': idempotencyKey,
    },
  }
}

export function setup() {
  if (!__ENV.K6_USER || !__ENV.K6_PASSWORD) {
    throw new Error('Set K6_USER and K6_PASSWORD in the environment.')
  }

  const login = http.post(
    `${BASE_URL}/api/auth/login`,
    JSON.stringify({ username: __ENV.K6_USER, password: __ENV.K6_PASSWORD }),
    { headers: { 'Content-Type': 'application/json' } },
  )
  if (login.status !== 200) {
    throw new Error(`Load-test login failed with HTTP ${login.status}.`)
  }
  const token = login.json('token')
  const runId = Date.now().toString(36).toUpperCase()
  const accounts = []

  for (let index = 0; index < 200; index += 1) {
    const account = http.post(
      `${BASE_URL}/api/accounts`,
      JSON.stringify({
        accountNumber: `LT${runId}${String(index).padStart(3, '0')}`,
        holderName: `Load Test Account ${index + 1}`,
        homeCountry: 'IN',
      }),
      { headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' } },
    )
    if (account.status !== 201) {
      throw new Error(`Account setup failed at index ${index} with HTTP ${account.status}.`)
    }
    accounts.push(account.json('id'))
  }

  return { token, runId, accounts }
}

function amount() {
  const roll = Math.random()
  if (roll < 0.70) return Number((100 + Math.random() * 4900).toFixed(2))
  if (roll < 0.90) return Number((5000 + Math.random() * 25000).toFixed(2))
  if (roll < 0.98) return Number((30000 + Math.random() * 19000).toFixed(2))
  return Number((50000 + Math.random() * 30000).toFixed(2))
}

function country() {
  const roll = Math.random()
  if (roll < 0.75) return 'IN'
  if (roll < 0.85) return 'US'
  if (roll < 0.91) return 'GB'
  if (roll < 0.96) return 'SG'
  return 'AE'
}

export default function (data) {
  const accountIndex = (__VU * 7 + __ITER) % data.accounts.length
  const idempotencyKey = `${data.runId}-${__VU}-${__ITER}`
  const features = WITH_FEATURES
    ? FEATURE_VECTORS[__ITER % FEATURE_VECTORS.length]
    : undefined
  const body = {
    accountId: data.accounts[accountIndex],
    merchant: 'Load Test Merchant',
    amount: amount(),
    currency: 'INR',
    country: country(),
    deviceId: `k6-device-${__VU % 20}`,
    ...(features ? { features } : {}),
  }

  const response = http.post(
    `${BASE_URL}/api/transactions`,
    JSON.stringify(body),
    requestHeaders(data.token, idempotencyKey),
  )
  paymentLatency.add(response.timings.duration)
  paymentErrors.add(response.status !== 201)
  check(response, { 'transaction created': (res) => res.status === 201 })
}
