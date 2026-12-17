import { useState } from 'react'
import { Field, Notice, ThemeToggle } from '../components/ui.jsx'
import { api } from '../lib/api.js'
import { EVENTS } from '../lib/format.js'

const CHOICES = ['EVACUATE', 'VENTILATOR', 'OXYGEN', 'DIALYSIS', 'WHEELCHAIR']

export default function QuickHelp() {
  const [event, setEvent] = useState('EVACUATE')
  const [pos, setPos] = useState(null)
  const [locating, setLocating] = useState(false)
  const [error, setError] = useState('')
  const [sent, setSent] = useState(null)
  const [busy, setBusy] = useState(false)
  const [phone, setPhone] = useState('')

  function locate() {
    setError(''); setLocating(true)
    if (!navigator.geolocation) { setLocating(false); return setError('This browser cannot share a location') }
    navigator.geolocation.getCurrentPosition(
      (p) => { setPos({ lat: p.coords.latitude, lon: p.coords.longitude }); setLocating(false) },
      () => { setError('Could not get your location. Allow location access and try again.'); setLocating(false) },
      { enableHighAccuracy: true, timeout: 10000 },
    )
  }

  async function submit(e) {
    e.preventDefault()
    setError('')
    const digits = phone.replace(/\D/g, '')
    if (digits.length < 10) return setError('Enter a phone number with at least 10 digits')
    setBusy(true)
    // The quick-help API has no phone field; the number goes into the temporary ID so responders can call back.
    const box = `QH-${digits}`
    try {
      await api.quickHelp({ box, msg: Date.now(), event, ...(pos ? { ...pos, live: 1 } : {}) })
      setSent(box)
    } catch (err) {
      setError(err.status === 409 ? 'This number is already registered. Please call 112.' : err.message)
    } finally { setBusy(false) }
  }

  return (
    <div className="auth">
      <div className="auth-theme"><ThemeToggle /></div>
      <div className="card auth-card">
        {sent ? (
          <div className="auth-head">
            <h1>Request received</h1>
            <p>Your {EVENTS[event].toLowerCase()} request is saved as <b className="mono">{sent}</b> and is visible to responders as unverified.</p>
            <p>This does not guarantee that help will arrive. If you are in danger, call 112.</p>
            <a className="btn" href="#/">Back</a>
          </div>
        ) : (
          <>
            <div className="auth-head"><h1>Quick help</h1><p>For families without a LifeLine box. No account needed.</p></div>
            <form className="form" onSubmit={submit}>
              <span className="field-label">What do you need?</span>
              <div className="choice-grid">
                {CHOICES.map((c) => <button type="button" key={c} className={`choice ${c === event ? 'on' : ''}`} onClick={() => setEvent(c)}>{EVENTS[c]}</button>)}
              </div>
              <Field label="Phone number" hint="Responders will see this number."><input required type="tel" maxLength={20} value={phone} onChange={(e) => setPhone(e.target.value)} placeholder="98765 43210" /></Field>
              <button type="button" className="btn block" onClick={locate} disabled={locating}>
                {locating ? 'Finding you…' : pos ? `Location added (${pos.lat.toFixed(4)}, ${pos.lon.toFixed(4)})` : 'Add my location'}
              </button>
              <Notice>{error}</Notice>
              <button className="btn pri block" disabled={busy}>{busy ? 'Sending…' : 'Send help request'}</button>
            </form>
            <div className="auth-foot"><a className="link" href="#/">Back to sign in</a><span className="muted">In danger, call 112.</span></div>
          </>
        )}
      </div>
    </div>
  )
}
