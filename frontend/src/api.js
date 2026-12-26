import { getToken, clearToken, refreshSession } from './auth'

export class ApiError extends Error {
  constructor(status) {
    super(`HTTP ${status}`)
    this.status = status
  }
}

export async function api(path, { method = 'GET', body } = {}, allowRetry = true) {
  const token = getToken()
  const res = await fetch(path, {
    method,
    credentials: 'same-origin',
    headers: {
      ...(body ? { 'Content-Type': 'application/json' } : {}),
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
    },
    body: body ? JSON.stringify(body) : undefined,
  })

  // If the short-lived access token expired, try one silent refresh via the httpOnly cookie.
  if (res.status === 401 && token && allowRetry && !path.startsWith('/api/auth/')) {
    const renewed = await refreshSession()
    if (renewed) {
      return api(path, { method, body }, false)
    }
    clearToken()
    window.dispatchEvent(new Event('auth:logout'))
  } else if (res.status === 401 && token) {
    clearToken()
    window.dispatchEvent(new Event('auth:logout'))
  }
  if (!res.ok) throw new ApiError(res.status)
  return res.status === 204 ? null : res.json()
}
