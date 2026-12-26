// Short-lived access JWT is kept strictly in memory (never sessionStorage/localStorage).
// Session persistence across reloads uses the httpOnly SameSite=Lax refresh cookie.
let accessToken = null

export const CSRF_HEADER = { 'X-FraudGuard-CSRF': '1' }

export const getToken = () => accessToken
export const setToken = (token) => {
  accessToken = token
}
export const clearToken = () => {
  accessToken = null
}

function parseToken(token) {
  try {
    const payload = token.split('.')[1].replace(/-/g, '+').replace(/_/g, '/')
    return JSON.parse(atob(payload))
  } catch {
    return null
  }
}

// Reads the username and role from the token. This is for display only:
// the backend is what actually enforces permissions.
export function currentUser() {
  if (!accessToken) return null
  const claims = parseToken(accessToken)
  if (!claims || (claims.exp && claims.exp * 1000 < Date.now())) {
    clearToken()
    return null
  }
  return { username: claims.sub, role: claims.role }
}

export async function refreshSession() {
  try {
    const res = await fetch('/api/auth/refresh', {
      method: 'POST',
      credentials: 'same-origin',
      headers: CSRF_HEADER,
    })
    if (!res.ok) {
      clearToken()
      return null
    }
    const data = await res.json()
    setToken(data.token)
    return currentUser()
  } catch {
    clearToken()
    return null
  }
}

export async function logoutSession() {
  try {
    await fetch('/api/auth/logout', {
      method: 'POST',
      credentials: 'same-origin',
      headers: CSRF_HEADER,
    })
  } finally {
    clearToken()
  }
}
