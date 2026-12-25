import { useEffect, useState } from 'react'
import {
  Bar,
  BarChart,
  CartesianGrid,
  Legend,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts'
import { api } from '../api'
import { money, parseReasons, riskScore } from '../format'
import { customUtcRange, presetUtcRange, utcDateInput } from '../dashboardDateRange'
import LiveStamp from './LiveStamp'
import DecisionBadge from './DecisionBadge'

const DAY_MS = 24 * 60 * 60 * 1000

const RANGE_OPTIONS = [
  { value: '24h', label: 'Last 24 hours' },
  { value: '7d', label: 'Last 7 days' },
  { value: '30d', label: 'Last 30 days' },
  { value: 'custom', label: 'Custom range' },
]

const DECISION_ROWS = [
  { key: 'APPROVE', label: 'Approved', color: '#23836d' },
  { key: 'REVIEW', label: 'Review decisions', color: '#c58a16' },
  { key: 'BLOCK', label: 'Blocked', color: '#c4494c' },
]

const count = (value) => Number(value || 0)
const formatTime = (value) =>
  new Intl.DateTimeFormat(undefined, { hour: '2-digit', minute: '2-digit' }).format(new Date(value))

function activityDescription(activity) {
  const parsed = activity.details?.match(/^alert=(\d+), status=([A-Z_]+), reviewer=(.+)$/)
  if (!parsed) return activity.details || 'Alert review recorded'
  const status = parsed[2] === 'CONFIRMED_FRAUD' ? 'confirmed fraud' : 'marked false positive'
  return `${parsed[3]} ${status} · alert #${parsed[1]}`
}

function formatPeriod(period, customRange) {
  if (period === '24h') return 'Last 24 hours · UTC'
  if (period === '7d') return 'Last 7 days · UTC'
  if (period === '30d') return 'Last 30 days · UTC'
  if (customRange) return `${customRange.fromDate} — ${customRange.toDate} · UTC`
  return 'Choose dates and apply'
}

export default function Overview({ onOpenQueue, onOpenTransaction }) {
  const initialWeek = presetUtcRange('7d')
  const [period, setPeriod] = useState('7d')
  const [customStart, setCustomStart] = useState(() => utcDateInput(initialWeek.from))
  const [customEnd, setCustomEnd] = useState(() =>
    utcDateInput(new Date(initialWeek.to.getTime() - DAY_MS)),
  )
  const [appliedCustom, setAppliedCustom] = useState(null)
  const [rangeError, setRangeError] = useState('')
  const [stats, setStats] = useState(null)
  const [transactions, setTransactions] = useState([])
  const [loadedRange, setLoadedRange] = useState(null)
  const [alerts, setAlerts] = useState([])
  const [activity, setActivity] = useState([])
  const [activityError, setActivityError] = useState(false)
  const [error, setError] = useState('')
  const [loading, setLoading] = useState(true)
  const [updatedAt, setUpdatedAt] = useState(null)

  useEffect(() => {
    if (period === 'custom' && !appliedCustom) return undefined

    let active = true

    async function load() {
      const range = period === 'custom' ? appliedCustom : presetUtcRange(period)
      const from = range.from.toISOString()
      const to = range.to.toISOString()
      const statsParams = new URLSearchParams({ from, to })
      const transactionParams = new URLSearchParams({ page: '0', size: '20', from, to })
      const results = await Promise.allSettled([
        api(`/api/stats?${statsParams}`),
        api(`/api/transactions?${transactionParams}`),
        api('/api/alerts?status=OPEN&page=0&size=5'),
        api('/api/audit/recent'),
      ])
      if (!active) return

      const failures = []
      if (results[0].status === 'fulfilled' && results[1].status === 'fulfilled') {
        setStats(results[0].value)
        setTransactions(results[1].value)
        setUpdatedAt(new Date())
        setLoadedRange({
          period,
          fromDate: appliedCustom?.fromDate,
          toDate: appliedCustom?.toDate,
        })
      } else {
        if (results[0].status !== 'fulfilled') failures.push('dashboard statistics')
        if (results[1].status !== 'fulfilled') failures.push('recent transactions')
      }
      if (results[2].status === 'fulfilled') {
        setAlerts(results[2].value)
      } else {
        failures.push('open alerts')
      }
      if (results[3].status === 'fulfilled') {
        setActivity(results[3].value)
        setActivityError(false)
      } else {
        setActivityError(true)
      }

      setError(
        failures.length
          ? `Could not refresh ${failures.join(', ')}. Previously loaded information is retained.`
          : '',
      )
      setLoading(false)
    }

    load()
    const timer = setInterval(load, 15000)
    return () => {
      active = false
      clearInterval(timer)
    }
  }, [period, appliedCustom])

  function changePeriod(event) {
    const next = event.target.value
    setPeriod(next)
    setLoading(next !== 'custom')
    setRangeError('')
    if (next === 'custom') setAppliedCustom(null)
  }

  function applyCustomRange(event) {
    event.preventDefault()
    try {
      const range = customUtcRange(customStart, customEnd)
      setAppliedCustom({ ...range, fromDate: customStart, toDate: customEnd })
      setLoading(true)
      setRangeError('')
    } catch (rangeFailure) {
      setRangeError(rangeFailure.message)
    }
  }

  if (!stats) {
    return (
      <section className="overview">
        <div className="overview-header">
          <div>
            <p className="overview-kicker">FraudGuard / Risk operations</p>
            <h1 className="overview-title">Overview</h1>
            <p className="overview-description">Transaction decisions and analyst workload.</p>
          </div>
        </div>
        {error ? (
          <p role="alert" className="rounded-md border border-danger/20 bg-danger-tint px-4 py-3 text-sm text-danger-ink">
            {error}
          </p>
        ) : (
          <div className="grid gap-3" aria-label="Loading overview">
            <div className="h-24 animate-pulse rounded-lg border border-line bg-white" />
            <div className="h-72 animate-pulse rounded-lg border border-line bg-white" />
          </div>
        )}
      </section>
    )
  }

  const decisions = stats.decisions ?? {}
  const loadedWindowLabel = loadedRange
    ? formatPeriod(loadedRange.period, loadedRange)
    : 'the previous reporting window'
  const selectedWindowLabel = formatPeriod(period, appliedCustom)
  const rangePending = period === 'custom'
    ? !appliedCustom ||
      !loadedRange ||
      loadedRange.period !== 'custom' ||
      loadedRange.fromDate !== appliedCustom.fromDate ||
      loadedRange.toDate !== appliedCustom.toDate
    : !loadedRange || loadedRange.period !== period
  const decisionTotal = count(decisions.APPROVE) + count(decisions.REVIEW) + count(decisions.BLOCK)
  const daily = (stats.daily ?? []).map((point) => ({
    ...point,
    label: point.date.slice(5),
  }))
  const recentFlagged = transactions
    .filter((transaction) => transaction.decision !== 'APPROVE')
    .sort((a, b) => Number(b.score || 0) - Number(a.score || 0))
    .slice(0, 5)
  const openAlertsByDecision = stats.openAlertsByDecision ?? {}
  const maxDailyVolume = daily.reduce(
    (max, point) => Math.max(max, count(point.approve) + count(point.review) + count(point.block)),
    0,
  )
  const minNonZeroDailyVolume = daily.reduce((min, point) => {
    const volume = count(point.approve) + count(point.review) + count(point.block)
    return volume > 0 ? Math.min(min, volume) : min
  }, Number.POSITIVE_INFINITY)
  const useSqrtScale =
    Number.isFinite(minNonZeroDailyVolume) &&
    minNonZeroDailyVolume > 0 &&
    maxDailyVolume / minNonZeroDailyVolume >= 8
  const kpis = [
    { label: 'Payments processed', value: count(stats.totalTransactions), note: 'Selected reporting window', tone: 'text-ink' },
    { label: 'Approved', value: count(decisions.APPROVE), note: 'Transaction decisions', tone: 'text-safe-ink' },
    { label: 'Review decisions', value: count(decisions.REVIEW), note: 'Not an alert-record count', tone: 'text-caution-ink' },
    { label: 'Blocked', value: count(decisions.BLOCK), note: 'Transaction decisions', tone: 'text-danger-ink' },
  ]

  return (
    <section className="overview">
      <header className="overview-header overview-header-filter">
        <div>
          <p className="overview-kicker">FraudGuard / Risk operations</p>
          <h1 className="overview-title">Overview</h1>
          <p className="overview-description">Transaction decisions and analyst workload.</p>
        </div>
        <div className="range-controls">
          <div className="range-toolbar">
            <label className="range-select-label" htmlFor="dashboard-range">Reporting window</label>
            <select id="dashboard-range" value={period} onChange={changePeriod} className="range-select">
              {RANGE_OPTIONS.map((option) => (
                <option key={option.value} value={option.value}>{option.label}</option>
              ))}
            </select>
            <LiveStamp at={updatedAt} />
          </div>
          {period === 'custom' && (
            <form className="custom-range-form" onSubmit={applyCustomRange}>
              <label>
                <span>From (UTC)</span>
                <input type="date" value={customStart} max={utcDateInput(new Date())} onChange={(event) => setCustomStart(event.target.value)} required />
              </label>
              <label>
                <span>To (UTC)</span>
                <input type="date" value={customEnd} min={customStart} max={utcDateInput(new Date())} onChange={(event) => setCustomEnd(event.target.value)} required />
              </label>
              <button type="submit" className="action-primary px-3 py-2 transition-colors">Apply</button>
            </form>
          )}
          {rangeError && <p role="alert" className="range-error">{rangeError}</p>}
        </div>
      </header>

      {rangePending && (
        <p className="range-notice">
          {period === 'custom' && !appliedCustom
            ? `Dashboard values remain on ${loadedWindowLabel} until you apply the selected dates.`
            : `Updating to ${selectedWindowLabel}; displayed results still reflect ${loadedWindowLabel}.`}
        </p>
      )}
      {error && (
        <p role="alert" className="mb-4 rounded-md border border-caution/30 bg-caution-tint px-4 py-3 text-sm text-caution-ink">
          {error}
        </p>
      )}

      <dl className="kpi-grid">
        {kpis.map((item) => (
          <div className="kpi-panel" key={item.label}>
            <dt className="kpi-label">{item.label}</dt>
            <dd className={`kpi-value ${item.tone}`}>{item.value.toLocaleString()}</dd>
            <p className="kpi-footnote">{item.note}</p>
          </div>
        ))}
      </dl>

      <div className={`queue-strip ${stats.openAlerts > 0 ? 'has-alerts' : ''}`}>
        <div>
          <p className="queue-title">
            {stats.openAlerts === 0
              ? 'No alerts are waiting for review'
              : `${count(stats.openAlerts).toLocaleString()} open alert records`}
          </p>
          <p className="queue-copy">
            Alerts are records, not REVIEW decisions. Current open alerts include{' '}
            {count(openAlertsByDecision.BLOCK).toLocaleString()} blocked and{' '}
            {count(openAlertsByDecision.REVIEW).toLocaleString()} review decisions.
          </p>
        </div>
        {stats.openAlerts > 0 && (
          <button onClick={onOpenQueue} className="action-primary px-3.5 py-2 transition-colors">
            Open queue
          </button>
        )}
      </div>

      <div className="dashboard-grid">
        <section className="data-panel">
          <div className="panel-heading">
            <div>
              <h2 className="panel-title">Daily payment activity</h2>
              <p className="panel-caption">{loadedWindowLabel}</p>
            </div>
            {useSqrtScale && (
              <span className="chart-scale-note" title="Hover values remain actual transaction counts">
                Compressed scale
              </span>
            )}
          </div>
          <div className="chart-scroll">
            <div className="chart-inner" style={{ minWidth: `${Math.max(100, daily.length * 54)}px` }}>
              <ResponsiveContainer width="100%" height="100%">
                <BarChart data={daily} barCategoryGap="28%">
                  <CartesianGrid stroke="#e8edf0" strokeDasharray="2 4" vertical={false} />
                  <XAxis
                    dataKey="label"
                    interval={0}
                    tick={{ fill: '#788791', fontSize: 10 }}
                    axisLine={{ stroke: '#dce2e6' }}
                    tickLine={false}
                  />
                  <YAxis
                    allowDecimals={false}
                    scale={useSqrtScale ? 'sqrt' : 'auto'}
                    domain={[0, 'auto']}
                    width={38}
                    tick={{ fill: '#788791', fontSize: 10 }}
                    axisLine={false}
                    tickLine={false}
                  />
                  <Tooltip
                    cursor={{ fill: 'rgba(25, 45, 59, 0.045)' }}
                    contentStyle={{ borderRadius: 6, border: '1px solid #d9e0e5', fontSize: 12 }}
                    labelFormatter={(label, payload) => payload?.[0]?.payload?.date ?? label}
                  />
                  <Legend
                    verticalAlign="top"
                    align="right"
                    iconType="circle"
                    iconSize={7}
                    wrapperStyle={{ fontSize: 11, paddingBottom: 8 }}
                  />
                  <Bar dataKey="approve" name="Approved" stackId="decisions" fill="#23836d" />
                  <Bar dataKey="review" name="Review" stackId="decisions" fill="#c58a16" />
                  <Bar dataKey="block" name="Blocked" stackId="decisions" fill="#c4494c" radius={[3, 3, 0, 0]} />
                </BarChart>
              </ResponsiveContainer>
            </div>
          </div>
          {maxDailyVolume === 0 && (
            <p className="chart-empty-note">No transactions in this window; UTC dates are retained on the chart.</p>
          )}
          {useSqrtScale && (
            <p className="chart-empty-note">Square-root axis keeps smaller-volume days visible; tooltip values are actual counts.</p>
          )}
        </section>

        <section className="data-panel">
          <div className="panel-heading">
            <div>
              <h2 className="panel-title">Decision distribution</h2>
              <p className="panel-caption">Selected reporting window</p>
            </div>
          </div>
          <div className="decision-breakdown">
            {DECISION_ROWS.map((row) => {
              const value = count(decisions[row.key])
              const share = decisionTotal ? (value / decisionTotal) * 100 : 0
              return (
                <div className="decision-row" key={row.key}>
                  <div className="decision-row-label">
                    <span className="flex items-center gap-2">
                      <span className="size-2 rounded-full" style={{ backgroundColor: row.color }} />
                      {row.label}
                    </span>
                    <span className="decision-count">
                      {value.toLocaleString()} <span className="font-normal text-muted">· {share.toFixed(1)}%</span>
                    </span>
                  </div>
                  <div className="decision-track" aria-hidden="true">
                    <div className="decision-fill" style={{ width: `${share}%`, backgroundColor: row.color }} />
                  </div>
                </div>
              )
            })}
          </div>
          <div className="border-t border-[#edf0f2] px-[18px] py-3 text-[11px] text-muted">
            {decisionTotal.toLocaleString()} decisions in this window
          </div>
        </section>
      </div>

      <div className="dashboard-grid">
        <section className="data-panel">
          <div className="panel-heading">
            <div>
              <h2 className="panel-title">Recent flagged transactions</h2>
              <p className="panel-caption">Flagged payments in {loadedWindowLabel} · highest risk first · select a row for details</p>
            </div>
          </div>
          {loading && transactions.length === 0 ? (
            <p className="empty-inline">Loading transactions…</p>
          ) : recentFlagged.length === 0 ? (
            <p className="empty-inline">No flagged transactions in this reporting window.</p>
          ) : (
            <div className="table-wrap">
              <table className="data-table min-w-[670px]">
                <thead>
                  <tr>
                    <th>Transaction</th>
                    <th>Amount</th>
                    <th>Risk score</th>
                    <th>Decision</th>
                    <th>Reason</th>
                  </tr>
                </thead>
                <tbody>
                  {recentFlagged.map((transaction) => {
                    const reasons = parseReasons(transaction.reason)
                    return (
                      <tr
                        key={transaction.id}
                        className="clickable-row"
                        tabIndex={0}
                        aria-label={`Open transaction ${transaction.id} details`}
                        onClick={() => onOpenTransaction(transaction)}
                        onKeyDown={(event) => {
                          if (event.key === 'Enter' || event.key === ' ') {
                            event.preventDefault()
                            onOpenTransaction(transaction)
                          }
                        }}
                      >
                        <td className="font-mono text-[11px]">#{transaction.id}</td>
                        <td className="font-semibold mono-number">{money(transaction.amount, transaction.currency)}</td>
                        <td className="font-semibold mono-number">{riskScore(transaction.score)}</td>
                        <td><DecisionBadge decision={transaction.decision} /></td>
                        <td className="max-w-[13rem] truncate text-muted" title={transaction.reason}>
                          {reasons.map((reason) => reason.label).join(', ') || transaction.reason || 'No reason recorded'}
                        </td>
                      </tr>
                    )
                  })}
                </tbody>
              </table>
            </div>
          )}
        </section>

        <section className="data-panel">
          <div className="panel-heading">
            <div>
              <h2 className="panel-title">Open alert queue</h2>
              <p className="panel-caption">Most recently raised records · independent of date filter</p>
            </div>
            {stats.openAlerts > 0 && (
              <button onClick={onOpenQueue} className="text-xs font-bold text-steel hover:underline">
                View all
              </button>
            )}
          </div>
          {loading && alerts.length === 0 ? (
            <p className="empty-inline">Loading open alerts…</p>
          ) : alerts.length === 0 ? (
            <p className="empty-inline">No open alerts returned by the service.</p>
          ) : (
            <ul className="ops-list">
              {alerts.slice(0, 5).map((alert) => {
                const transaction = alert.transaction
                return (
                  <li className="ops-row" key={alert.id}>
                    <div className="min-w-0">
                      <p className="ops-primary">{transaction?.merchant ?? 'Transaction details unavailable'}</p>
                      <p className="ops-secondary">Alert #{alert.id} · {formatTime(alert.createdAt)}</p>
                    </div>
                    <span className="ops-amount">
                      {transaction ? money(transaction.amount, transaction.currency) : '—'}
                    </span>
                    {transaction && (
                      <span className="ops-score" aria-label={`Risk score ${riskScore(transaction.score)}`}>
                        {riskScore(transaction.score)}
                      </span>
                    )}
                  </li>
                )
              })}
            </ul>
          )}
        </section>
      </div>

      <section className="data-panel activity-panel">
        <div className="panel-heading">
          <div>
            <h2 className="panel-title">Recent analyst activity</h2>
            <p className="panel-caption">Persisted alert-review actions from the audit log</p>
          </div>
        </div>
        {activityError ? (
          <p className="empty-inline" role="alert">Analyst activity could not be loaded from the audit service.</p>
        ) : activity.length === 0 ? (
          <p className="empty-inline">No analyst review activity has been recorded yet.</p>
        ) : (
          <ul className="ops-list">
            {activity.map((entry) => (
              <li className="activity-row" key={entry.id}>
                <span className="activity-mark" aria-hidden="true" />
                <div className="min-w-0">
                  <p className="ops-primary">{activityDescription(entry)}</p>
                  <p className="ops-secondary">{new Date(entry.createdAt).toLocaleString()}</p>
                </div>
                <span className="activity-label">ALERT REVIEW</span>
              </li>
            ))}
          </ul>
        )}
      </section>
    </section>
  )
}
