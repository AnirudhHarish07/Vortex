export const EVENTS = {
  EVACUATE: 'Evacuation',
  VENTILATOR: 'Ventilator',
  OXYGEN: 'Oxygen',
  DIALYSIS: 'Dialysis',
  WHEELCHAIR: 'Wheelchair',
  POWER_OFF: 'Power cut',
  POWER_ON: 'Power restored',
  CHECKIN: 'Check-in',
  CANCEL: 'Cancel',
}
export const STATUSES = ['New', 'Assigned', 'Reached', 'Closed']
export const LEVELS = ['Now', 'Soon', 'Monitor']

export const isActive = (a) => !a.withdrawn && a.status !== 'Closed' && a.event !== 'CANCEL'

// The API returns the ranking reason but no level field, so read the level from it
// (mirrors eventRank in the backend).
export function levelOf(a) {
  if (!isActive(a)) return 'Closed'
  if (LEVELS.includes(a.priority_override)) return a.priority_override
  const r = a.priority_reason || ''
  if (r.startsWith('Urgent: household') || r.startsWith('Urgent: dialysis') || r.startsWith('Now')) return 'Now'
  if (r.startsWith('Soon')) return 'Soon'
  if (r === 'Dialysis session due') {
    const due = Date.parse(a.household?.next_dialysis_due)
    return due > Date.now() ? 'Soon' : 'Now'
  }
  if (r.startsWith('Power outage')) return a.time_to_spare_s <= 0 ? 'Now' : 'Soon'
  return 'Monitor'
}

export function duration(seconds) {
  if (seconds == null || !Number.isFinite(seconds)) return '—'
  const s = Math.abs(Math.floor(seconds))
  const d = Math.floor(s / 86400), h = Math.floor((s % 86400) / 3600), m = Math.floor((s % 3600) / 60)
  if (d) return `${d}d ${h}h`
  if (h) return `${h}h ${String(m).padStart(2, '0')}m`
  return `${m}m ${String(s % 60).padStart(2, '0')}s`
}

export function ago(iso, at = Date.now()) {
  const t = Date.parse(iso)
  if (!Number.isFinite(t)) return 'never'
  const s = Math.max(0, Math.floor((at - t) / 1000))
  if (s < 60) return `${s}s ago`
  if (s < 3600) return `${Math.floor(s / 60)}m ago`
  if (s < 86400) return `${Math.floor(s / 3600)}h ago`
  return `${Math.floor(s / 86400)}d ago`
}

export function dateTime(iso) {
  const t = Date.parse(iso)
  return Number.isFinite(t) ? new Date(t).toLocaleString('en-IN', { dateStyle: 'medium', timeStyle: 'short' }) : '—'
}

export function tempPassword() {
  const chars = 'ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789'
  return Array.from(crypto.getRandomValues(new Uint8Array(14)), (b) => chars[b % chars.length]).join('')
}

export function passwordProblem(value) {
  const bytes = new TextEncoder().encode(value).length
  if (bytes < 12) return 'Password must be at least 12 characters'
  if (bytes > 72) return 'Password must be at most 72 bytes'
  return null
}
