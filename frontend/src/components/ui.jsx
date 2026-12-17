import { useEffect, useState } from 'react'
import { levelOf } from '../lib/format.js'

const PATHS = {
  dashboard: 'M3 3h7v7H3zM14 3h7v7h-7zM3 14h7v7H3zM14 14h7v7h-7z',
  map: 'M9 4 3 6v14l6-2 6 2 6-2V4l-6 2-6-2zM9 4v14M15 6v14',
  alerts: 'M12 3l10 18H2L12 3zM12 9v5M12 17v.5',
  power: 'M13 2 4 14h7l-1 8 9-12h-7l1-8z',
  homes: 'M3 11 12 3l9 8M5 10v11h14V10M10 21v-6h4v6',
  resources: 'M3 7l9-4 9 4v10l-9 4-9-4V7zM3 7l9 4 9-4M12 11v10',
  admin: 'M12 3l8 3v6c0 5-3.5 8-8 9-4.5-1-8-4-8-9V6l8-3zM9 12l2 2 4-4',
  audit: 'M5 3h14v18H5zM8 8h8M8 12h8M8 16h5',
  devices: 'M4 5h16v11H4zM8 20h8M12 16v4M7 9h.01M11 9h.01M15 9h.01',
  profile: 'M12 12a4 4 0 1 0 0-8 4 4 0 0 0 0 8zM4 21a8 8 0 0 1 16 0',
  sun: 'M12 8a4 4 0 1 0 0 8 4 4 0 0 0 0-8zM12 2v2M12 20v2M2 12h2M20 12h2M5 5l1.5 1.5M17.5 17.5 19 19M5 19l1.5-1.5M17.5 6.5 19 5',
  moon: 'M20 14.5A8 8 0 0 1 9.5 4 8 8 0 1 0 20 14.5z',
  search: 'M11 5a6 6 0 1 0 0 12 6 6 0 0 0 0-12zM20 20l-4.5-4.5',
  pulse: 'M3 13h4l2-6 4 11 2-5h6',
}

export function Icon({ name, size = 16 }) {
  return (
    <svg viewBox="0 0 24 24" width={size} height={size} fill="none" stroke="currentColor" strokeWidth="1.7" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
      <path d={PATHS[name]} />
    </svg>
  )
}

export function LevelPill({ alert }) {
  const level = levelOf(alert)
  const label = level === 'Closed' ? (alert.withdrawn || alert.event === 'CANCEL' ? 'Withdrawn' : 'Closed') : level
  return <span className={`pill ${level.toLowerCase()}`}><span className="pip" />{label}</span>
}

export function ThemeToggle() {
  const [theme, setTheme] = useState(document.documentElement.dataset.theme || 'dark')
  useEffect(() => {
    document.documentElement.dataset.theme = theme
    try { localStorage.setItem('ll-theme', theme) } catch { /* private mode */ }
  }, [theme])
  const next = theme === 'dark' ? 'light' : 'dark'
  return (
    <button type="button" className="iconbtn" title={`Switch to ${next} theme`} aria-label={`Switch to ${next} theme`} onClick={() => setTheme(next)}>
      <Icon name={theme === 'dark' ? 'sun' : 'moon'} />
    </button>
  )
}

export function Modal({ title, onClose, children, wide }) {
  useEffect(() => {
    const on = (e) => e.key === 'Escape' && onClose()
    window.addEventListener('keydown', on)
    return () => window.removeEventListener('keydown', on)
  }, [onClose])
  return (
    <div className="modal-back">
      <div className={`modal ${wide ? 'wide' : ''}`} role="dialog" aria-modal="true" aria-label={title}>
        <div className="card-h"><h3>{title}</h3><button type="button" className="btn small" onClick={onClose}>Close</button></div>
        <div className="modal-body">{children}</div>
      </div>
    </div>
  )
}

export function Field({ label, hint, children }) {
  return <label className="field"><span className="field-label">{label}</span>{children}{hint && <span className="field-hint">{hint}</span>}</label>
}

export const Notice = ({ kind = 'error', children }) => children ? <div className={`notice ${kind}`}>{children}</div> : null

export function Battery({ label, value }) {
  if (value == null) return null
  return (
    <div className="batt" title="Approximate">
      <span>{label}</span>
      <span className="batt-bar"><i className={value <= 20 ? 'low' : value <= 50 ? 'mid' : ''} style={{ width: `${value}%` }} /></span>
      <span className="mono">~{value}%</span>
    </div>
  )
}
