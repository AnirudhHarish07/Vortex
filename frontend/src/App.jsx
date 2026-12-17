import { useCallback, useEffect, useState } from 'react'
import { Icon, Notice, ThemeToggle } from './components/ui.jsx'
import { api, session, setUnauthorizedHandler } from './lib/api.js'
import { isActive } from './lib/format.js'
import { useHashRoute, useNow, usePoll } from './lib/hooks.js'
import { Accounts, AuditLog } from './views/Admin.jsx'
import Alerts from './views/Alerts.jsx'
import Dashboard from './views/Dashboard.jsx'
import Family from './views/Family.jsx'
import Households from './views/Households.jsx'
import Login from './views/Login.jsx'
import MapPage from './views/MapPage.jsx'
import Outages from './views/Outages.jsx'
import QuickHelp from './views/QuickHelp.jsx'
import Resources from './views/Resources.jsx'
import Devices from './views/Devices.jsx'
import History from './views/History.jsx'
import Profile from './views/Profile.jsx'
import HouseholdSignup from './views/HouseholdSignup.jsx'
import PasswordReset from './views/PasswordReset.jsx'
import Coverage from './views/Coverage.jsx'

const NAV = [
  { head: 'Operations', items: [
    { id: 'dashboard', label: 'Dashboard', icon: 'dashboard', View: Dashboard },
    { id: 'map', label: 'Live Map', icon: 'map', View: MapPage },
    { id: 'alerts', label: 'Alerts', icon: 'alerts', View: Alerts },
    { id: 'outages', label: 'Power Outages', icon: 'power', View: Outages },
  ] },
  { head: 'Response', items: [
    { id: 'coverage', label: 'Coverage', icon: 'map', View: Coverage },
    { id: 'households', label: 'Households', icon: 'homes', View: Households },
    { id: 'resources', label: 'Resources', icon: 'resources', View: Resources },
    { id: 'devices', label: 'Devices & Mesh', icon: 'devices', View: Devices },
    { id: 'history', label: 'History', icon: 'audit', View: History },
  ] },
  { head: 'Administration', superOnly: true, items: [
    { id: 'accounts', label: 'Accounts', icon: 'admin', View: Accounts },
    { id: 'audit', label: 'Audit Log', icon: 'audit', View: AuditLog },
  ] },
  { head: 'Account', items: [{ id: 'profile', label: 'Admin Profile', icon: 'profile', View: Profile }] },
]
const ROLE_LABELS = { super_admin: 'Super admin', admin: 'Admin', responder: 'Responder' }

export default function App() {
  const [user, setUser] = useState(session.get)
  const route = useHashRoute()

  const logout = useCallback(() => { session.clear(); setUser(null) }, [])
  useEffect(() => setUnauthorizedHandler(logout), [logout])
  const login = (value) => { session.set(value); setUser(value); window.location.hash = '/' }
  const passwordChanged = () => {
    const next = { ...user, must_change_password: false }
    session.set(next); setUser(next)
  }

  if (route === 'help') return <QuickHelp />
  if (route === 'forgot-password') return <PasswordReset />
  if (route === 'household-signup') return <HouseholdSignup />
  if (!user) return <Login onLogin={login} />
  if (user.role === 'family') return <Family user={user} onLogout={logout} onPasswordChanged={passwordChanged} />
  return <Console user={user} route={route} onLogout={logout} />
}

async function loadConsole() {
  const [alerts, households, resources, status] = await Promise.all([api.alerts(), api.households(), api.resources(), api.status()])
  return { alerts, households, resources, lastSynced: status.last_synced, fetchedAt: Date.now() }
}

function Console({ user, route, onLogout }) {
  const { data, error, loading, refetch } = usePoll(loadConsole, 5000)
  const [query, setQuery] = useState('')
  const [collapsed, setCollapsed] = useState(false)
  const now = useNow()

  const groups = NAV.filter((g) => !g.superOnly || user.role === 'super_admin')
  const items = groups.flatMap((g) => g.items)
  const current = items.find((i) => i.id === route) || items[0]
  const { View } = current

  const active = (data?.alerts || []).filter(isActive)
  const badges = {
    alerts: active.length || null,
    outages: new Set(active.filter((a) => a.event === 'POWER_OFF').map((a) => a.box_id)).size || null,
    households: data?.households.length || null,
  }
  const online = !error
  const clock = new Date(now)

  return (
    <div className={`app ${collapsed ? 'collapsed' : ''}`}>
      <aside className="sidebar">
        <div className="brand">
          <div className="brand-mark"><Icon name="pulse" /></div>
          <div className="brand-text"><div className="t1">VIORA</div><div className="t2">Response Command</div></div>
          <span className={`live-pill ${online ? '' : 'down'}`}><span className="dot" />{online ? 'Live' : 'Offline'}</span>
        </div>
        <nav className="nav">
          {groups.map((g) => (
            <div className="nav-group" key={g.head}>
              <div className="head">{g.head}</div>
              {g.items.map((i) => (
                <a key={i.id} href={`#/${i.id}`} title={i.label} className={i.id === current.id ? 'active' : ''}>
                  <span className="ico"><Icon name={i.icon} /></span>
                  <span className="lbl">{i.label}</span>
                  {badges[i.id] && <span className={`badge ${i.id === 'households' ? '' : 'crit'}`}>{badges[i.id]}</span>}
                </a>
              ))}
            </div>
          ))}
        </nav>
        <div className="side-foot">
          <div className="avatar">{(user.name || user.role).slice(0, 2).toUpperCase()}</div>
          <div className="user-min"><div className="nm">{user.name}</div><div className="ro">{ROLE_LABELS[user.role] || user.role}</div></div>
          <button type="button" className="btn small" onClick={onLogout}>Sign out</button>
        </div>
      </aside>
      <main className="main">
        <header className="topbar">
          <button type="button" className="iconbtn" aria-label="Toggle sidebar" onClick={() => setCollapsed(!collapsed)}>☰</button>
          <div className="crumbs"><span>VIORA</span><span className="sep">/</span><span className="now">{current.label}</span></div>
          <div className="clockbox">
            <span className="date">{clock.toLocaleDateString('en-IN', { weekday: 'short', day: '2-digit', month: 'short', year: 'numeric' })}</span>
            <span className="clock">{clock.toLocaleTimeString('en-IN', { hour12: false })}</span>
          </div>
          <label className="searchbox">
            <Icon name="search" size={14} />
            <input value={query} onChange={(e) => setQuery(e.target.value)} placeholder="Search box, address, event…" aria-label="Search" />
          </label>
          <div className="top-actions"><ThemeToggle /></div>
        </header>
        <div className="views">
          {error && <Notice>{error.message}. {data ? 'Showing the last data received; retrying…' : 'Retrying…'}</Notice>}
          {data
            ? <View {...data} query={query.trim().toLowerCase()} refresh={refetch} user={user} onLogout={onLogout} />
            : loading ? <div className="empty big">Loading…</div> : null}
        </div>
      </main>
    </div>
  )
}
