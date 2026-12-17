import { useState } from 'react'
import HouseholdForm from '../components/HouseholdForm.jsx'
import { Field, Icon, Notice, ThemeToggle } from '../components/ui.jsx'
import { api } from '../lib/api.js'
import { EVENTS, dateTime, passwordProblem } from '../lib/format.js'
import { usePoll } from '../lib/hooks.js'

const MESSAGES = {
  New: 'Received. Waiting for a responder.',
  Assigned: 'A responder has assigned help.',
  Reached: 'Responders have reached you.',
  Closed: 'This request is closed.',
}

export default function Family({ user, onLogout, onPasswordChanged }) {
  return (
    <div className="family">
      <header className="topbar">
        <div className="brand flat"><div className="brand-mark"><Icon name="pulse" /></div><div className="brand-text"><div className="t1">LifeLine</div><div className="t2">Family · {user.box_id}</div></div></div>
        <div className="top-actions end"><ThemeToggle /><button type="button" className="btn" onClick={onLogout}>Sign out</button></div>
      </header>
      <div className="family-body">
        {user.must_change_password
          ? <ChangePassword user={user} onDone={onPasswordChanged} />
          : <FamilyHome user={user} />}
      </div>
    </div>
  )
}

function ChangePassword({ user, onDone }) {
  const [password, setPassword] = useState('')
  const [again, setAgain] = useState('')
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)

  async function submit(e) {
    e.preventDefault()
    const problem = passwordProblem(password) || (password !== again && 'The two passwords do not match')
    if (problem) return setError(problem)
    setError(''); setBusy(true)
    try {
      await api.patchHousehold(user.box_id, { password })
      onDone()
    } catch (err) { setError(err.message); setBusy(false) }
  }

  return (
    <div className="card pad narrow">
      <h3 className="form-title">Choose your own password</h3>
      <p className="muted">You signed in with a temporary password. Set a new one to continue.</p>
      <form className="form" onSubmit={submit}>
        <Field label="New password" hint="At least 12 characters."><input required type="password" autoComplete="new-password" value={password} onChange={(e) => setPassword(e.target.value)} /></Field>
        <Field label="Repeat new password"><input required type="password" autoComplete="new-password" value={again} onChange={(e) => setAgain(e.target.value)} /></Field>
        <Notice>{error}</Notice>
        <button className="btn pri block" disabled={busy}>Save password</button>
      </form>
    </div>
  )
}

function FamilyHome({ user }) {
  const home = usePoll(() => api.household(user.box_id), 0)
  const alerts = usePoll(api.alerts, 10000)
  const [saved, setSaved] = useState('')

  async function save({ box_id, ...values }) {
    setSaved('')
    await api.patchHousehold(box_id, values)
    await home.refetch()
    setSaved('Your details have been updated.')
  }

  const rows = (alerts.data || [])
    .filter((a) => !['CHECKIN', 'CANCEL'].includes(a.event))
    .sort((a, b) => Date.parse(b.received_at) - Date.parse(a.received_at))

  return (
    <div className="family-grid">
      <div>
        <h2 className="subhead first">My requests</h2>
        <Notice>{alerts.error?.message}</Notice>
        {!rows.length && !alerts.loading && <div className="card empty big">No requests yet. When you press a button on your LifeLine remote, it will appear here.</div>}
        {rows.map((a) => (
          <div className="card request" key={a.id}>
            <div className="row between"><b>{EVENTS[a.event]}</b><span className="muted small">{dateTime(a.received_at)}</span></div>
            <div className={`request-state ${a.withdrawn ? 'closed' : a.status.toLowerCase()}`}>{a.withdrawn ? 'You cancelled this request.' : MESSAGES[a.status]}</div>
            {!a.withdrawn && a.assignments.map((x) => <div className="muted small" key={x.id}>Help assigned: {x.resource}</div>)}
          </div>
        ))}
      </div>
      <div className="card pad">
        <h3 className="form-title">My household</h3>
        <Notice kind="ok">{saved}</Notice>
        <Notice>{home.error?.message}</Notice>
        {home.data && <HouseholdForm key={home.data.updated_at} household={home.data} family submitLabel="Save my details" onSubmit={save} />}
      </div>
    </div>
  )
}
