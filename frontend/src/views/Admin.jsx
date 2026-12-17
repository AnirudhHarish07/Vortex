import { useCallback, useState } from 'react'
import { Field, Modal, Notice } from '../components/ui.jsx'
import { api } from '../lib/api.js'
import { dateTime, passwordProblem, tempPassword } from '../lib/format.js'
import { usePoll } from '../lib/hooks.js'

const locked = (u) => u.locked_until && Date.parse(u.locked_until) > Date.now()

export function Accounts({ query }) {
  const { data, error: loadError, refetch } = usePoll(api.users, 15000)
  const [form, setForm] = useState({ username: '', password: '', role: 'responder' })
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const [issued, setIssued] = useState(null)
  const closeIssued = useCallback(() => setIssued(null), [])

  async function run(action, message) {
    setError(''); setNotice('')
    try { await action(); setNotice(message); refetch(); return true } catch (e) { setError(e.message); return false }
  }

  async function create(e) {
    e.preventDefault()
    const problem = passwordProblem(form.password)
    if (problem) return setError(problem)
    const values = { ...form, username: form.username.trim() }
    if (data?.some((u) => u.username === values.username)) return setError('That username already exists')
    if (await run(() => api.createUser(values), `Account ${values.username} created`)) setForm({ username: '', password: '', role: 'responder' })
  }

  async function reset(u) {
    if (!window.confirm(`Reset the password for ${u.username}? Their current password will stop working.`)) return
    const password = tempPassword()
    if (await run(() => api.patchUser(u.username, { password }), `Password reset for ${u.username}`)) setIssued({ username: u.username, password })
  }

  const rows = (data || []).filter((u) => !query || `${u.username} ${u.role}`.toLowerCase().includes(query))

  return (
    <div className="view">
      <div className="section-h">
        <div><div className="eyebrow">Administration</div><h1>Official accounts</h1><div className="sub">Accounts are issued here. There is no public sign-up.</div></div>
      </div>
      <Notice>{error || loadError?.message}</Notice>
      <Notice kind="ok">{notice}</Notice>
      <div className="two-col">
        <div className="card tbl-wrap">
          <table className="tbl">
            <thead><tr><th>Username</th><th>Role</th><th>State</th><th /></tr></thead>
            <tbody>
              {!rows.length && <tr><td colSpan="4" className="empty">No accounts found.</td></tr>}
              {rows.map((u) => (
                <tr key={u.id}>
                  <td className="mono">{u.username}</td>
                  <td>{u.role === 'super_admin' ? 'Super admin' : (
                    <select value={u.role} aria-label={`Role for ${u.username}`} onChange={(e) => run(() => api.patchUser(u.username, { role: e.target.value }), `${u.username} is now ${e.target.value}`)}>
                      <option value="responder">Responder</option>
                      <option value="admin">Admin</option>
                    </select>
                  )}</td>
                  <td>{!u.active ? <span className="pill closed"><span className="pip" />Disabled</span> : locked(u) ? <span className="pill soon"><span className="pip" />Locked</span> : <span className="pill monitor"><span className="pip" />Active</span>}</td>
                  <td className="row end">
                    {u.role !== 'super_admin' && (
                      <>
                        {locked(u) && <button type="button" className="btn small" onClick={() => run(() => api.patchUser(u.username, { unlock: true }), `${u.username} unlocked`)}>Unlock</button>}
                        <button type="button" className="btn small" onClick={() => reset(u)}>Reset password</button>
                        <button type="button" className="btn small" onClick={() => {
                          if (u.active && !window.confirm(`Disable ${u.username}? They will be signed out.`)) return
                          run(() => api.setUserActive(u.username, !u.active), `${u.username} ${u.active ? 'disabled' : 'enabled'}`)
                        }}>{u.active ? 'Disable' : 'Enable'}</button>
                      </>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
        <div className="card pad">
          <h3 className="form-title">Issue an account</h3>
          <form className="form" onSubmit={create}>
            <Field label="Username"><input required maxLength={100} autoComplete="off" value={form.username} onChange={(e) => setForm({ ...form, username: e.target.value })} /></Field>
            <Field label="Password" hint="At least 12 characters."><input required type="password" autoComplete="new-password" value={form.password} onChange={(e) => setForm({ ...form, password: e.target.value })} /></Field>
            <Field label="Role">
              <select value={form.role} onChange={(e) => setForm({ ...form, role: e.target.value })}>
                <option value="responder">Responder</option>
                <option value="admin">Admin</option>
              </select>
            </Field>
            <button className="btn pri">Create account</button>
          </form>
        </div>
      </div>
      {issued && (
        <Modal title="New password" onClose={closeIssued}>
          <p>Give this to the official. It is shown <b>only once</b>.</p>
          <dl className="kv creds"><dt>Username</dt><dd className="mono">{issued.username}</dd><dt>Password</dt><dd className="mono">{issued.password}</dd></dl>
          <div className="form-actions"><button type="button" className="btn pri" onClick={closeIssued}>I have noted it down</button></div>
        </Modal>
      )}
    </div>
  )
}

export function AuditLog({ query }) {
  const { data, error } = usePoll(api.audit, 15000)
  const rows = (data || []).filter((r) => !query || `${r.actor} ${r.action} ${r.target}`.toLowerCase().includes(query))
  return (
    <div className="view">
      <div className="section-h">
        <div><div className="eyebrow">Administration</div><h1>Audit log</h1><div className="sub">The latest 200 recorded actions, newest first.</div></div>
      </div>
      <Notice>{error?.message}</Notice>
      <div className="card tbl-wrap">
        <table className="tbl">
          <thead><tr><th>Time</th><th>Actor</th><th>Action</th><th>Target</th></tr></thead>
          <tbody>
            {!rows.length && <tr><td colSpan="4" className="empty">No entries.</td></tr>}
            {rows.map((r) => <tr key={r.id}><td>{dateTime(r.time)}</td><td className="mono">{r.actor}</td><td className="mono">{r.action}</td><td className="wrap">{r.target}</td></tr>)}
          </tbody>
        </table>
      </div>
    </div>
  )
}
