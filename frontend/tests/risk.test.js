import test from 'node:test'
import assert from 'node:assert/strict'
import { riskScore } from '../src/format.js'
import { toneFor } from '../src/risk.js'
import { customUtcRange, presetUtcRange } from '../src/dashboardDateRange.js'

test('risk score labels retain decimal risk-score semantics', () => {
  assert.equal(riskScore(0.4), '0.40')
  assert.equal(riskScore(0.876), '0.88')
  assert.equal(riskScore(null), '—')
})

test('risk tones follow the configured review and block boundaries', () => {
  assert.equal(toneFor(0.39), 'safe')
  assert.equal(toneFor(0.4), 'caution')
  assert.equal(toneFor(0.79), 'caution')
  assert.equal(toneFor(0.8), 'danger')
})

test('calendar presets include complete UTC dates and a full 24-hour rolling window', () => {
  const now = new Date('2026-12-05T15:00:00.000Z')
  const week = presetUtcRange('7d', now)
  assert.equal(week.from.toISOString(), '2026-11-29T00:00:00.000Z')
  assert.equal(week.to.toISOString(), '2026-12-06T00:00:00.000Z')

  const day = presetUtcRange('24h', now)
  assert.equal(day.to.getTime() - day.from.getTime(), 24 * 60 * 60 * 1000)
})

test('custom UTC dates use an exclusive next-day end and reject invalid ranges', () => {
  const range = customUtcRange('2026-12-01', '2026-12-03')
  assert.equal(range.from.toISOString(), '2026-12-01T00:00:00.000Z')
  assert.equal(range.to.toISOString(), '2026-12-04T00:00:00.000Z')
  assert.throws(() => customUtcRange('2026-12-04', '2026-12-03'), RangeError)
  assert.throws(() => customUtcRange('2025-01-01', '2026-01-02'), RangeError)
})
