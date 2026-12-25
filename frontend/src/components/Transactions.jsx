import { useEffect, useState } from 'react'
import { api } from '../api'
import { money, parseReasons, pct } from '../format'
import { TONE_DOT, toneFor } from '../risk'
import DecisionBadge from './DecisionBadge'
import LiveStamp from './LiveStamp'
import PageHeader from './PageHeader'
import Pager from './Pager'
import Segmented from './Segmented'

const PAGE_SIZE = 20

const FILTERS = [
  { value: 'ALL', label: 'All' },
  { value: 'APPROVE', label: 'Approved' },
  { value: 'REVIEW', label: 'Needs review' },
  { value: 'BLOCK', label: 'Blocked' },
]

const th = 'px-4 py-2.5 font-medium'

function TransactionDetails({ transaction, onClose }) {
  const reasons = parseReasons(transaction.reason)
  const fields = [
    { label: 'Account', value: `#${transaction.accountId}` },
    { label: 'Merchant', value: transaction.merchant },
    { label: 'Country', value: transaction.country },
    { label: 'Device', value: transaction.deviceId || 'Not recorded' },
    { label: 'Transaction time', value: new Date(transaction.createdAt).toLocaleString() },
    { label: 'Model score', value: pct(transaction.mlScore) },
  ]

  return (
    <section className="transaction-detail data-panel" aria-labelledby="transaction-detail-title">
      <div className="panel-heading">
        <div>
          <p className="overview-kicker">Transaction record</p>
          <h2 id="transaction-detail-title" className="panel-title mt-1">
            Transaction <span className="font-mono">#{transaction.id}</span>
          </h2>
        </div>
        <button type="button" className="detail-close" onClick={onClose}>Back to transactions</button>
      </div>

      <div className="transaction-detail-summary">
        <div>
          <p className="kpi-label">Amount</p>
          <p className="transaction-detail-amount">{money(transaction.amount, transaction.currency)}</p>
        </div>
        <div>
          <p className="kpi-label">Decision</p>
          <div className="mt-2"><DecisionBadge decision={transaction.decision} /></div>
        </div>
        <div>
          <p className="kpi-label">Risk score</p>
          <p className="transaction-detail-score">
            <span className={`size-2 rounded-full ${TONE_DOT[toneFor(Number(transaction.score) || 0)]}`} />
            {pct(transaction.score)}
          </p>
        </div>
      </div>

      <dl className="transaction-detail-fields">
        {fields.map((field) => (
          <div key={field.label}>
            <dt>{field.label}</dt>
            <dd>{field.value || 'Not recorded'}</dd>
          </div>
        ))}
      </dl>

      <div className="transaction-reason">
        <h3>Decision reason</h3>
        {reasons.length ? (
          <ul>
            {reasons.map((reason, index) => (
              <li key={`${reason.label}-${index}`}>
                <span className="font-medium">{reason.label}</span>
                {reason.detail && <span className="text-muted">: {reason.detail}</span>}
              </li>
            ))}
          </ul>
        ) : transaction.reason ? (
          <p>{transaction.reason}</p>
        ) : (
          <p className="text-muted">No decision reason was stored for this transaction.</p>
        )}
      </div>
    </section>
  )
}

export default function Transactions({
  dashboardTransaction = null,
  onClearDashboardTransaction = () => {},
}) {
  const [decision, setDecision] = useState('ALL')
  const [page, setPage] = useState(0)
  const [rows, setRows] = useState([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')
  const [updatedAt, setUpdatedAt] = useState(null)
  const [searchInput, setSearchInput] = useState('')
  const [search, setSearch] = useState('')
  const [selectedTransaction, setSelectedTransaction] = useState(null)

  useEffect(() => {
    let active = true

    async function load() {
      try {
        const params = new URLSearchParams({ page, size: PAGE_SIZE })
        if (decision !== 'ALL') params.set('decision', decision)
        if (search) params.set('search', search)
        const data = await api(`/api/transactions?${params}`)
        if (active) {
          setRows(data)
          setError('')
          setUpdatedAt(new Date())
        }
      } catch (err) {
        if (active) {
          setError(
            err.status === 403
              ? 'Your account is not allowed to view transactions.'
              : 'Could not load transactions. Check that the backend is running.',
          )
        }
      } finally {
        if (active) setLoading(false)
      }
    }

    load()
    const timer = setInterval(load, 10000)
    return () => {
      active = false
      clearInterval(timer)
    }
  }, [decision, page, search])

  function changeDecision(value) {
    setDecision(value)
    setPage(0)
    setLoading(true)
  }

  function changePage(next) {
    setPage(next)
    setLoading(true)
  }

  function submitSearch(event) {
    event.preventDefault()
    setSearch(searchInput.trim())
    setPage(0)
    setLoading(true)
  }

  function clearSearch() {
    setSearchInput('')
    setSearch('')
    setPage(0)
    setLoading(true)
  }

  function closeDetails() {
    setSelectedTransaction(null)
    onClearDashboardTransaction()
  }

  return (
    <section>
      <PageHeader title="Transactions" note={<LiveStamp at={updatedAt} />}>
        <Segmented label="Filter by decision" options={FILTERS} value={decision} onChange={changeDecision} />
      </PageHeader>

      <form className="transaction-search" role="search" onSubmit={submitSearch}>
        <label htmlFor="transaction-search-input">Search transactions</label>
        <div className="transaction-search-controls">
          <input
            id="transaction-search-input"
            type="search"
            maxLength={100}
            value={searchInput}
            onChange={(event) => setSearchInput(event.target.value)}
            placeholder="Transaction ID, account, merchant, country, or device"
          />
          <button type="submit" className="action-primary px-4 py-2 transition-colors">Search</button>
          {search && (
            <button type="button" onClick={clearSearch} className="detail-close">Clear search</button>
          )}
        </div>
      </form>

      {(selectedTransaction || dashboardTransaction) && (
        <TransactionDetails
          transaction={selectedTransaction || dashboardTransaction}
          onClose={closeDetails}
        />
      )}

      {error && (
        <p role="alert" className="mb-4 rounded-md border border-danger/20 bg-danger-tint px-3.5 py-2.5 text-sm text-danger-ink">
          {error}
        </p>
      )}

      {loading && rows.length === 0 ? (
        <p className="text-muted">Loading transactions…</p>
      ) : rows.length === 0 ? (
        <div className="empty-state p-8">
          <p className="font-display text-lg font-semibold">No transactions match this search</p>
          <p className="mt-1 text-muted">
            {search
              ? `No results for “${search}” with the selected decision filter.`
              : 'Try another decision filter, or wait for new payments to arrive.'}
          </p>
        </div>
      ) : (
        <div className="overflow-x-auto rounded-lg border border-line bg-white">
          <table className="w-full min-w-[900px] text-left text-sm">
            <thead className="border-b border-line bg-mist/60 text-muted">
              <tr>
                <th className={th}>ID</th>
                <th className={th}>Time</th>
                <th className={th}>Account</th>
                <th className={th}>Merchant</th>
                <th className={`${th} text-right`}>Amount</th>
                <th className={th}>Country</th>
                <th className={th}>Decision</th>
                <th className={`${th} text-right`}>Risk</th>
                <th className={`${th} text-right`}>Model</th>
                <th className={th}>Reason</th>
              </tr>
            </thead>
            <tbody>
              {rows.map((transaction) => {
                const reasons = parseReasons(transaction.reason)
                return (
                  <tr key={transaction.id} className="border-b border-line last:border-0 hover:bg-mist/50">
                    <td className="px-4 py-3 font-mono text-muted">
                      <button
                        type="button"
                        onClick={() => setSelectedTransaction(transaction)}
                        className="transaction-id-link"
                        aria-label={`View transaction ${transaction.id} details`}
                      >
                        #{transaction.id}
                      </button>
                    </td>
                    <td className="whitespace-nowrap px-4 py-3">{new Date(transaction.createdAt).toLocaleString()}</td>
                    <td className="px-4 py-3">#{transaction.accountId}</td>
                    <td className="px-4 py-3">{transaction.merchant}</td>
                    <td className="whitespace-nowrap px-4 py-3 text-right font-medium tabular-nums">
                      {money(transaction.amount, transaction.currency)}
                    </td>
                    <td className="px-4 py-3">{transaction.country}</td>
                    <td className="px-4 py-3">
                      <DecisionBadge decision={transaction.decision} />
                    </td>
                    <td className="px-4 py-3 text-right tabular-nums">
                      <span className="inline-flex items-center justify-end gap-2">
                        <span className={`size-2 rounded-full ${TONE_DOT[toneFor(Number(transaction.score) || 0)]}`} />
                        {pct(transaction.score)}
                      </span>
                    </td>
                    <td className="px-4 py-3 text-right tabular-nums text-muted">{pct(transaction.mlScore)}</td>
                    <td className="max-w-[16rem] truncate px-4 py-3 text-muted" title={transaction.reason}>
                      {reasons.map((reason) => reason.label).join(', ') || transaction.reason || 'No reason recorded'}
                    </td>
                  </tr>
                )
              })}
            </tbody>
          </table>
        </div>
      )}

      <Pager page={page} onChange={changePage} hasNext={rows.length >= PAGE_SIZE} />
    </section>
  )
}
