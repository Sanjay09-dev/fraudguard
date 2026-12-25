const DAY_MS = 24 * 60 * 60 * 1000

export function utcDateInput(date) {
  return date.toISOString().slice(0, 10)
}

export function presetUtcRange(preset, now = new Date()) {
  if (preset === '24h') {
    return {
      from: new Date(now.getTime() - DAY_MS),
      to: new Date(now.getTime()),
    }
  }

  const days = preset === '7d' ? 7 : preset === '30d' ? 30 : null
  if (days === null) throw new RangeError(`Unsupported dashboard date preset: ${preset}`)

  const todayStart = Date.UTC(now.getUTCFullYear(), now.getUTCMonth(), now.getUTCDate())
  return {
    from: new Date(todayStart - (days - 1) * DAY_MS),
    to: new Date(todayStart + DAY_MS),
  }
}

export function customUtcRange(startDate, endDate) {
  const from = parseUtcDate(startDate)
  const end = parseUtcDate(endDate)
  if (from > end) throw new RangeError('Start date must not be after end date')

  const to = new Date(end.getTime() + DAY_MS)
  if (to.getTime() - from.getTime() > 366 * DAY_MS) {
    throw new RangeError('Custom date range cannot exceed 366 days')
  }
  return { from, to }
}

function parseUtcDate(value) {
  if (typeof value !== 'string' || !/^\d{4}-\d{2}-\d{2}$/.test(value)) {
    throw new RangeError('Choose a valid start and end date')
  }
  const parsed = new Date(`${value}T00:00:00.000Z`)
  if (Number.isNaN(parsed.getTime()) || utcDateInput(parsed) !== value) {
    throw new RangeError('Choose a valid start and end date')
  }
  return parsed
}
