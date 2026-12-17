import { useState } from 'react'
import { Field, Icon, Notice, ThemeToggle } from '../components/ui.jsx'
import { api } from '../lib/api.js'

export default function Login({ onLogin }) {
  const [kind, setKind] = useState('official')
  const [id, setId] = useState('')
  const [password, setPassword] = useState('')
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)

  async function submit(e) {
    e.preventDefault()
    setError(''); setBusy(true)
    try {
      const family = kind === 'family'
      const result = await api.login(family ? { box_id: id.trim(), password } : { username: id.trim(), password })
      onLogin({ ...result, name: id.trim() })
    } catch (err) { setError(err.message); setBusy(false) }
  }

  return (
    <div className="auth">
      <div className="auth-theme"><ThemeToggle /></div>
      <div className="card auth-card">
        <div className="auth-head">
          <div className="brand-mark big"><Icon name="pulse" size={26} /></div>
          <h1>VIORA</h1>
          <p>Emergency response command centre</p>
        </div>
        <div className="seg wide">
          <button type="button" className={kind === 'official' ? 'on' : ''} onClick={() => { setKind('official'); setError('') }}>Responder / Admin</button>
          <button type="button" className={kind === 'family' ? 'on' : ''} onClick={() => { setKind('family'); setError('') }}>Family</button>
        </div>
        <form className="form" onSubmit={submit}>
          <Field label={kind === 'family' ? 'Box ID' : 'Username'}>
            <input required autoFocus value={id} onChange={(e) => setId(e.target.value)} placeholder={kind === 'family' ? 'BOX-014' : ''} autoComplete="username" />
          </Field>
          <Field label="Password">
            <input required type="password" value={password} onChange={(e) => setPassword(e.target.value)} autoComplete="current-password" />
          </Field>
          <Notice>{error}</Notice>
          <button className="btn pri block" disabled={busy}>{busy ? 'Signing in…' : 'Sign in'}</button>
        </form>
        <div className="auth-foot">
          <div className="auth-links"><a className="link" href="#/forgot-password">Forgot password?</a><a className="link" href="#/household-signup">Create household account</a></div>
          Not registered and need help? <a className="link" href="#/help">Send a quick help request</a>
          <span className="muted">LifeLine does not replace emergency services. In danger, call 112.</span>
        </div>
      </div>
    </div>
  )
}
