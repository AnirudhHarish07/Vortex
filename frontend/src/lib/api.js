const BASE = (import.meta.env.VITE_API_URL || '').replace(/\/$/, '')
const KEY = 'll-session'

export const session = {
  get() { try { return JSON.parse(sessionStorage.getItem(KEY)) } catch { return null } },
  set(value) { sessionStorage.setItem(KEY, JSON.stringify(value)) },
  clear() { sessionStorage.removeItem(KEY) },
}

let onUnauthorized = () => {}
export function setUnauthorizedHandler(fn) { onUnauthorized = fn }

async function request(path, { method = 'GET', body, anonymous = false } = {}) {
  const headers = { Accept: 'application/json' }
  const token = !anonymous && session.get()?.access_token
  if (token) headers.Authorization = `Bearer ${token}`
  if (body !== undefined) headers['Content-Type'] = 'application/json'

  let response
  try {
    response = await fetch(BASE + path, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) })
  } catch {
    throw Object.assign(new Error('Cannot reach the LifeLine server'), { status: 0 })
  }
  const data = await response.json().catch(() => null)
  if (!response.ok) {
    if (response.status === 401 && token) onUnauthorized()
    let message = data?.error || `Request failed (HTTP ${response.status})`
    if (response.status === 429) message = 'Too many attempts. Wait a minute and try again.'
    if ([502, 503, 504].includes(response.status)) message = 'Cannot reach the LifeLine server'
    throw Object.assign(new Error(message), { status: response.status })
  }
  return data
}

const enc = encodeURIComponent
export const api = {
  health: () => request('/health', { anonymous: true }),
  login: (body) => request('/api/login', { method: 'POST', body, anonymous: true }),
  alerts: () => request('/api/alerts'),
  patchAlert: (id, body) => request(`/api/alerts/${enc(id)}/status`, { method: 'PATCH', body }),
  status: () => request('/api/status'),
  households: () => request('/api/households'),
  household: (box) => request(`/api/households/${enc(box)}`),
  registerHousehold: (body) => request('/api/households', { method: 'POST', body }),
  patchHousehold: (box, body) => request(`/api/households/${enc(box)}`, { method: 'PATCH', body }),
  resources: () => request('/api/resources'),
  addResource: (body) => request('/api/resources', { method: 'POST', body }),
  assign: (alert_id, resource_id) => request('/api/assignments', { method: 'POST', body: { alert_id, resource_id } }),
  quickHelp: (body) => request('/api/quick-help', { method: 'POST', body, anonymous: true }),
  users: () => request('/api/admin/users'),
  createUser: (body) => request('/api/admin/users', { method: 'POST', body }),
  patchUser: (name, body) => request(`/api/admin/users/${enc(name)}`, { method: 'PATCH', body }),
  setUserActive: (name, active) => request(`/api/admin/users/${enc(name)}/active`, { method: 'PATCH', body: { active } }),
  audit: () => request('/api/admin/audit'),
}
