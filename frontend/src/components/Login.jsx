import { useState } from 'react'
import { api } from '../api'
import { setToken } from '../auth'
import Mark from './Mark'
const field = 'login-field w-full px-3.5'

export default function Login({ onLogin }) {
  const [username, setUsername] = useState('')
  const [password, setPassword] = useState('')
  const [show, setShow] = useState(false)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)

  async function submit(e) {
    e.preventDefault()
    setError('')
    setBusy(true)
    try {
      const data = await api('/api/auth/login', {
        method: 'POST',
        body: { username, password },
      })
      setToken(data.token)
      onLogin()
    } catch (err) {
      setError(
        err.status === 429
          ? 'Too many attempts. Try again in a few minutes.'
          : err.status === 401
            ? "That username and password don't match. Check them and try again."
            : "Can't reach the server. Check that the backend is running on port 8080.",
      )
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="login-shell grid md:grid-cols-[1.04fr_0.96fr]">
      <section className="login-brand on-dark hidden min-h-screen flex-col justify-between px-12 py-9 text-white md:flex xl:px-16">
        <div className="relative z-10 flex items-center gap-3">
          <span className="brand-mark">
            <Mark className="size-6" />
          </span>
          <div>
            <span className="block font-display text-[16px] font-semibold tracking-tight">FraudGuard</span>
            <span className="block text-[10px] tracking-[0.12em] text-white/45">RISK OPERATIONS</span>
          </div>
        </div>

        <div className="relative z-10 max-w-lg py-16">
          <p className="mb-4 text-[11px] font-bold tracking-[0.17em] text-[#83b6ef]">INSTITUTIONAL RISK CONSOLE</p>
          <h1 className="font-display text-3xl font-semibold leading-[1.13] tracking-tight xl:text-[40px]">
            Clarity at the point where risk meets decision.
          </h1>
          <p className="mt-5 max-w-md text-[15px] leading-6 text-white/65">
            FraudGuard combines transaction rules and model signals, then gives analysts a clear,
            accountable review workflow.
          </p>
          <div className="mt-10 max-w-lg border-y border-white/10 py-5" aria-label="Configured decision thresholds">
            <p className="mb-4 text-[10px] font-bold uppercase tracking-[0.14em] text-white/45">
              Default decision thresholds · risk score
            </p>
            <div className="grid grid-cols-3 text-xs">
              <div className="border-l-2 border-[#3a9a7d] pl-3">
                <p className="font-semibold text-white/90">Approve</p>
                <p className="mt-1 font-mono text-white/55">&lt; 0.40</p>
              </div>
              <div className="border-l-2 border-[#c58a16] pl-3">
                <p className="font-semibold text-white/90">Review</p>
                <p className="mt-1 font-mono text-white/55">0.40 – 0.79</p>
              </div>
              <div className="border-l-2 border-[#c4494c] pl-3">
                <p className="font-semibold text-white/90">Block</p>
                <p className="mt-1 font-mono text-white/55">≥ 0.80</p>
              </div>
            </div>
          </div>
        </div>

        <p className="relative z-10 text-[11px] tracking-wide text-white/35">FRAUDGUARD · SECURE OPERATIONS</p>
      </section>

      <main className="login-form-area flex min-h-screen items-center justify-center px-6 py-12">
        <form onSubmit={submit} className="w-full max-w-[360px]">
          <div className="mb-9 flex items-center gap-3 md:hidden">
            <span className="brand-mark bg-ink">
              <Mark className="size-6" />
            </span>
            <span className="font-display text-lg font-semibold tracking-tight">FraudGuard</span>
          </div>

          <p className="mb-2 text-[10px] font-bold uppercase tracking-[0.14em] text-steel">Analyst workspace</p>
          <h2 className="font-display text-[28px] font-semibold tracking-tight">Sign in</h2>
          <p className="mt-1.5 text-sm text-muted">Use your assigned account to access risk operations.</p>

          <div className="mt-8 space-y-5">
            <label className="block">
              <span className="text-sm font-medium">Username</span>
              <input
                value={username}
                onChange={(e) => setUsername(e.target.value)}
                autoComplete="username"
                required
                className={`${field} mt-1.5`}
              />
            </label>

            <label className="block">
              <span className="text-sm font-medium">Password</span>
              <div className="relative mt-1.5">
                <input
                  type={show ? 'text' : 'password'}
                  value={password}
                  onChange={(e) => setPassword(e.target.value)}
                  autoComplete="current-password"
                  required
                  className={`${field} pr-16`}
                />
                <button
                  type="button"
                  onClick={() => setShow(!show)}
                  aria-pressed={show}
                  className="absolute inset-y-0 right-0 px-3.5 text-sm font-semibold text-steel"
                >
                  {show ? 'Hide' : 'Show'}
                </button>
              </div>
            </label>
          </div>

          {error && (
            <p role="alert" className="mt-5 rounded-md border border-danger/15 bg-danger-tint px-3.5 py-2.5 text-sm text-danger-ink">
              {error}
            </p>
          )}

          <button
            disabled={busy}
            className="login-submit mt-6 w-full transition-colors disabled:opacity-60"
          >
            {busy ? 'Signing in…' : 'Sign in'}
          </button>
        </form>
      </main>
    </div>
  )
}