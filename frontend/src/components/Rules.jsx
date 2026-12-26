import { useEffect, useState } from 'react'
import { api } from '../api'
import PageHeader from './PageHeader'

const NEEDS_THRESHOLD = new Set(['HIGH_AMOUNT', 'VELOCITY'])

export default function Rules() {
  const [rules, setRules] = useState([])
  const [drafts, setDrafts] = useState({})
  const [audit, setAudit] = useState([])
  const [loading, setLoading] = useState(true)
  const [saving, setSaving] = useState('')
  const [message, setMessage] = useState('')
  const [error, setError] = useState('')

  function applyLoadedData(ruleList, auditList) {
    setRules(ruleList)
    setAudit(auditList)
    const nextDrafts = {}
    for (const r of ruleList) {
      nextDrafts[r.code] = {
        enabled: r.enabled,
        weight: String(r.weight),
        thresholdValue: r.thresholdValue == null ? '' : String(r.thresholdValue),
      }
    }
    setDrafts(nextDrafts)
  }

  async function load() {
    setLoading(true)
    setError('')
    try {
      const [ruleList, auditList] = await Promise.all([
        api('/api/rules'),
        api('/api/rules/audit'),
      ])
      applyLoadedData(ruleList, auditList)
    } catch (err) {
      setError(err.status === 403 ? 'Admin access required to manage rules.' : 'Could not load rules.')
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => {
    let active = true
    Promise.all([api('/api/rules'), api('/api/rules/audit')])
      .then(([ruleList, auditList]) => {
        if (!active) return
        applyLoadedData(ruleList, auditList)
      })
      .catch((err) => {
        if (!active) return
        setError(err.status === 403 ? 'Admin access required to manage rules.' : 'Could not load rules.')
      })
      .finally(() => {
        if (active) setLoading(false)
      })
    return () => {
      active = false
    }
  }, [])

  function setDraft(code, patch) {
    setDrafts((prev) => ({
      ...prev,
      [code]: { ...prev[code], ...patch },
    }))
  }

  async function save(code) {
    const draft = drafts[code]
    const weight = Number(draft.weight)
    if (Number.isNaN(weight) || weight < 0 || weight > 1) {
      setError(`Weight for ${code} must be between 0 and 1.`)
      return
    }
    const payload = { enabled: Boolean(draft.enabled), weight }
    if (NEEDS_THRESHOLD.has(code)) {
      const thresholdValue = Number(draft.thresholdValue)
      if (Number.isNaN(thresholdValue) || thresholdValue <= 0) {
        setError(`Threshold for ${code} must be greater than 0.`)
        return
      }
      payload.thresholdValue = thresholdValue
    }

    setSaving(code)
    setError('')
    setMessage('')
    try {
      await api(`/api/rules/${code}`, { method: 'PATCH', body: payload })
      setMessage(`Saved ${code}.`)
      await load()
    } catch {
      setError(`Failed to save ${code}.`)
    } finally {
      setSaving('')
    }
  }

  return (
    <div className="space-y-6 px-4 py-6 md:px-7">
      <PageHeader
        eyebrow="ADMINISTRATION"
        title="Rules Engine"
        subtitle="Configure live rule weights, thresholds, and enabled state. Every change is written to the rule audit log."
      />

      {error && (
        <p role="alert" className="rounded-md border border-danger/20 bg-danger-tint px-4 py-2.5 text-sm text-danger-ink">
          {error}
        </p>
      )}
      {message && (
        <p role="status" className="rounded-md border border-emerald-200 bg-emerald-50 px-4 py-2.5 text-sm text-emerald-800">
          {message}
        </p>
      )}

      {loading ? (
        <p className="text-sm text-muted">Loading rules…</p>
      ) : (
        <div className="overflow-x-auto rounded-lg border border-black/10 bg-white">
          <table className="w-full text-left text-sm">
            <thead className="border-b border-black/10 bg-slate-50 text-xs uppercase tracking-wide text-muted">
              <tr>
                <th className="px-4 py-3">Rule</th>
                <th className="px-4 py-3">Enabled</th>
                <th className="px-4 py-3">Weight (0–1)</th>
                <th className="px-4 py-3">Threshold</th>
                <th className="px-4 py-3">Updated</th>
                <th className="px-4 py-3 text-right">Action</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-black/5">
              {rules.map((r) => {
                const draft = drafts[r.code] || { enabled: r.enabled, weight: String(r.weight), thresholdValue: '' }
                return (
                  <tr key={r.code}>
                    <td className="px-4 py-3">
                      <p className="font-mono text-xs font-semibold text-ink">{r.code}</p>
                      <p className="mt-0.5 text-xs text-muted">{r.description}</p>
                    </td>
                    <td className="px-4 py-3">
                      <input
                        type="checkbox"
                        checked={draft.enabled}
                        aria-label={`Enable ${r.code}`}
                        onChange={(e) => setDraft(r.code, { enabled: e.target.checked })}
                      />
                    </td>
                    <td className="px-4 py-3">
                      <input
                        type="number"
                        step="0.05"
                        min="0"
                        max="1"
                        value={draft.weight}
                        aria-label={`Weight for ${r.code}`}
                        onChange={(e) => setDraft(r.code, { weight: e.target.value })}
                        className="w-24 rounded border border-black/15 px-2 py-1 font-mono text-xs"
                      />
                    </td>
                    <td className="px-4 py-3">
                      {NEEDS_THRESHOLD.has(r.code) ? (
                        <input
                          type="number"
                          step="1"
                          min="1"
                          value={draft.thresholdValue}
                          aria-label={`Threshold for ${r.code}`}
                          onChange={(e) => setDraft(r.code, { thresholdValue: e.target.value })}
                          className="w-28 rounded border border-black/15 px-2 py-1 font-mono text-xs"
                        />
                      ) : (
                        <span className="text-xs text-muted">N/A</span>
                      )}
                    </td>
                    <td className="px-4 py-3 text-xs text-muted">
                      {r.updatedBy || 'system'}
                    </td>
                    <td className="px-4 py-3 text-right">
                      <button
                        type="button"
                        disabled={saving === r.code}
                        onClick={() => save(r.code)}
                        className="rounded bg-ink px-3 py-1.5 text-xs font-semibold text-white disabled:opacity-60"
                      >
                        {saving === r.code ? 'Saving…' : 'Save'}
                      </button>
                    </td>
                  </tr>
                )
              })}
            </tbody>
          </table>
        </div>
      )}

      <section className="rounded-lg border border-black/10 bg-white">
        <div className="border-b border-black/10 px-4 py-3">
          <h2 className="text-sm font-semibold text-ink">Recent rule changes</h2>
        </div>
        {audit.length === 0 ? (
          <p className="px-4 py-4 text-xs text-muted">No rule changes recorded yet.</p>
        ) : (
          <ul className="divide-y divide-black/5 text-xs">
            {audit.map((entry) => (
              <li key={entry.id} className="flex flex-wrap items-center justify-between gap-2 px-4 py-2.5">
                <div>
                  <span className="font-mono font-semibold text-ink">{entry.ruleCode}</span>{' '}
                  <span className="text-muted">by {entry.changedBy}</span>
                  <p className="mt-0.5 font-mono text-[11px] text-muted">{entry.details}</p>
                </div>
                <span className="text-[11px] text-muted">
                  {new Date(entry.changedAt).toISOString().replace('T', ' ').slice(0, 19)} UTC
                </span>
              </li>
            ))}
          </ul>
        )}
      </section>
    </div>
  )
}
