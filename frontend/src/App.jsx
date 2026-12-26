import { lazy, Suspense, useEffect, useState } from 'react'
import Login from './components/Login'
import Mark from './components/Mark'
import AlertQueue from './components/AlertQueue'
import Transactions from './components/Transactions'
import Rules from './components/Rules'
import { api } from './api'
import { clearToken, currentUser, logoutSession, refreshSession } from './auth'

const Overview = lazy(() => import('./components/Overview'))

function Icon({ children }) {
  return (
    <svg
      viewBox="0 0 24 24"
      className="size-5 shrink-0"
      fill="none"
      stroke="currentColor"
      strokeWidth="1.8"
      strokeLinecap="round"
      strokeLinejoin="round"
      aria-hidden="true"
    >
      {children}
    </svg>
  )
}

const TABS = [
  {
    id: 'overview',
    label: 'Overview',
    icon: <Icon><path d="M3 3h8v8H3zM13 3h8v5h-8zM13 11h8v10h-8zM3 14h8v7H3z" /></Icon>,
  },
  {
    id: 'alerts',
    label: 'Alerts',
    icon: <Icon><path d="M6 9a6 6 0 1 1 12 0c0 5 2 6 2 6H4s2-1 2-6z" /><path d="M10 19a2 2 0 0 0 4 0" /></Icon>,
  },
  {
    id: 'transactions',
    label: 'Transactions',
    icon: <Icon><path d="M8 6h13M8 12h13M8 18h13M3 6h.01M3 12h.01M3 18h.01" /></Icon>,
  },
  {
    id: 'rules',
    label: 'Rules',
    adminOnly: true,
    icon: <Icon><path d="M12 3l7 4v5c0 5-3.5 8-7 9-3.5-1-7-4-7-9V7l7-4z" /></Icon>,
  },
]

// Keeps the open-alert count in the sidebar fresh.
function useOpenAlerts(enabled) {
  const [count, setCount] = useState(0)

  useEffect(() => {
    if (!enabled) return undefined
    let active = true
    const load = () =>
      api('/api/stats')
        .then((s) => {
          if (active) setCount(s.openAlerts)
        })
        .catch(() => {})
    load()
    const timer = setInterval(load, 15000)
    window.addEventListener('alerts:changed', load)
    return () => {
      active = false
      clearInterval(timer)
      window.removeEventListener('alerts:changed', load)
    }
  }, [enabled])

  return count
}

export default function App() {
  const [user, setUser] = useState(currentUser)
  const [booting, setBooting] = useState(() => !currentUser())
  const [tab, setTab] = useState('overview')
  const [dashboardTransaction, setDashboardTransaction] = useState(null)
  const openAlerts = useOpenAlerts(Boolean(user))

  useEffect(() => {
    let active = true
    if (!currentUser()) {
      refreshSession().then((restored) => {
        if (!active) return
        setUser(restored)
        setBooting(false)
      })
    }
    return () => {
      active = false
    }
  }, [])

  useEffect(() => {
    const onLogout = () => setUser(null)
    window.addEventListener('auth:logout', onLogout)
    return () => window.removeEventListener('auth:logout', onLogout)
  }, [])

  async function logout() {
    await logoutSession()
    clearToken()
    setUser(null)
    setTab('overview')
  }

  if (booting) {
    return (
      <div className="flex min-h-screen items-center justify-center text-sm text-muted">
        Checking session…
      </div>
    )
  }

  if (!user) return <Login onLogin={() => setUser(currentUser())} />

  const role = user.role ? user.role.charAt(0) + user.role.slice(1).toLowerCase() : ''

  return (
    <div className="workspace-shell md:grid md:grid-cols-[224px_minmax(0,1fr)]">
      <aside className="sidebar on-dark flex flex-wrap items-center justify-between gap-x-4 gap-y-2 px-4 py-3 md:sticky md:top-0 md:h-screen md:flex-col md:items-stretch md:justify-start md:gap-7 md:px-3 md:py-5">
        <div className="flex items-center gap-3 md:px-2">
          <span className="brand-mark">
            <Mark className="size-6" />
          </span>
          <div>
            <span className="block font-display text-[16px] font-semibold tracking-tight">FraudGuard</span>
            <span className="block text-[10px] tracking-[0.12em] text-white/45">RISK OPERATIONS</span>
          </div>
        </div>

        <nav
          aria-label="Main"
          className="order-last flex w-full gap-1 overflow-x-auto md:order-none md:w-auto md:flex-1 md:flex-col md:overflow-visible"
        >
          <p className="nav-section-label hidden px-3 pb-2 md:block">Workspace</p>
          {TABS.filter((t) => !t.adminOnly || user.role === 'ADMIN').map((t) => (
            <button
              key={t.id}
              onClick={() => setTab(t.id)}
              aria-current={tab === t.id ? 'page' : undefined}
              className="nav-button flex items-center gap-3 whitespace-nowrap rounded-md px-3 py-2 text-[13px] font-semibold transition-colors"
            >
              {t.icon}
              {t.label}
              {t.id === 'alerts' && openAlerts > 0 && (
                <span className="ml-auto rounded px-1.5 py-0.5 text-[10px] font-bold text-white" style={{ backgroundColor: '#a94b4b' }}>
                  {openAlerts}
                </span>
              )}
            </button>
          ))}
        </nav>

        <div className="hidden border-t border-white/10 px-2 pt-4 md:block">
          <p className="nav-section-label mb-3">Signed in as</p>
          <p className="truncate text-sm font-semibold text-white">{user.username}</p>
          <p className="mt-0.5 text-xs text-white/55">{role} access</p>
        </div>
      </aside>

      <main className="workspace-main">
        <div className="topbar">
          <span className="topbar-session">Secure analyst session</span>
          <div className="flex items-center gap-3">
            <span className="topbar-user hidden sm:inline">{user.username}</span>
            <button onClick={logout} className="topbar-signout px-3 py-1.5 text-xs font-semibold transition-colors">
              Sign out
            </button>
          </div>
        </div>

        <div className="mx-auto max-w-[1420px]">
          {tab === 'overview' && (
            <Suspense
              fallback={
                <div className="px-6 py-10 text-sm text-slate-500">Loading overview…</div>
              }
            >
              <Overview
                onOpenQueue={() => setTab('alerts')}
                onOpenTransaction={(transaction) => {
                  setDashboardTransaction(transaction)
                  setTab('transactions')
                }}
              />
            </Suspense>
          )}
          {tab === 'alerts' && <AlertQueue />}
          {tab === 'transactions' && (
            <Transactions
              dashboardTransaction={dashboardTransaction}
              onClearDashboardTransaction={() => setDashboardTransaction(null)}
            />
          )}
          {tab === 'rules' && user.role === 'ADMIN' && <Rules />}
        </div>
      </main>
    </div>
  )
}