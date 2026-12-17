import { useState } from 'react'
import { LocationPicker } from './MapView.jsx'
import { Field, Notice } from './ui.jsx'

const DEPENDENCIES = ['UNKNOWN', 'VENTILATOR', 'OXYGEN', 'DIALYSIS', 'WHEELCHAIR', 'BEDRIDDEN']

const toLocalInput = (iso) => {
  const t = Date.parse(iso)
  if (!Number.isFinite(t)) return ''
  return new Date(t - new Date(t).getTimezoneOffset() * 60000).toISOString().slice(0, 16)
}

/** Used by officials to register or edit, and by families to update their own record. */
export default function HouseholdForm({ household: h, isNew, family, submitLabel, onSubmit }) {
  const [form, setForm] = useState(() => ({
    box_id: h?.box_id || '',
    address: h?.address || '', floor: h?.floor || '', landmark: h?.landmark || '',
    lat: h?.lat ?? '', lon: h?.lon ?? '',
    contact1_name: h?.contact1_name || '', contact1_phone: h?.contact1_phone || '',
    contact2_name: h?.contact2_name || '', contact2_phone: h?.contact2_phone || '',
    dependency: h?.dependency || 'UNKNOWN', can_walk: Boolean(h?.can_walk),
    backup_hours: h?.backup_hours ?? '', next_dialysis_due: toLocalInput(h?.next_dialysis_due),
    consent: Boolean(h?.consent),
  }))
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const set = (key) => (e) => setForm({ ...form, [key]: e.target.type === 'checkbox' ? e.target.checked : e.target.value })
  const input = (key, props = {}) => <input value={form[key]} onChange={set(key)} {...props} />
  const options = DEPENDENCIES.includes(form.dependency) ? DEPENDENCIES : [...DEPENDENCIES, form.dependency]

  async function submit(e) {
    e.preventDefault()
    setError(''); setBusy(true)
    const num = (v) => (v === '' ? null : Number(v))
    try {
      await onSubmit({
        ...form,
        box_id: form.box_id.trim(),
        lat: num(form.lat), lon: num(form.lon), backup_hours: num(form.backup_hours),
        next_dialysis_due: form.next_dialysis_due ? new Date(form.next_dialysis_due).toISOString() : null,
      })
    } catch (err) { setError(err.message) } finally { setBusy(false) }
  }

  return (
    <form onSubmit={submit} className="form">
      <div className="form-grid">
        <Field label="Box ID">{input('box_id', { required: true, maxLength: 64, disabled: !isNew, placeholder: 'BOX-014' })}</Field>
        <Field label="Dependency">
          <select value={form.dependency} onChange={set('dependency')}>{options.map((d) => <option key={d}>{d}</option>)}</select>
        </Field>
        <div className="span2"><Field label="Address">{input('address', { required: !family, placeholder: 'Door number, street, area' })}</Field></div>
        <Field label="Floor">{input('floor', { maxLength: 100, placeholder: '2nd floor' })}</Field>
        <Field label="Landmark">{input('landmark', { maxLength: 200, placeholder: 'Opposite the water tank' })}</Field>
        <Field label="Contact 1 name">{input('contact1_name', { required: isNew, maxLength: 120 })}</Field>
        <Field label="Contact 1 phone">{input('contact1_phone', { required: isNew, maxLength: 40, type: 'tel' })}</Field>
        <Field label="Contact 2 name">{input('contact2_name', { required: isNew, maxLength: 120 })}</Field>
        <Field label="Contact 2 phone">{input('contact2_phone', { required: isNew, maxLength: 40, type: 'tel' })}</Field>
        <Field label="Backup power (hours)" hint="How long the equipment runs without mains power. Leave blank if unknown.">
          {input('backup_hours', { type: 'number', min: 0, step: 'any' })}
        </Field>
        <Field label="Next dialysis due" hint="Only for dialysis patients.">{input('next_dialysis_due', { type: 'datetime-local' })}</Field>
        <Field label="Latitude">{input('lat', { type: 'number', min: -90, max: 90, step: 'any' })}</Field>
        <Field label="Longitude">{input('lon', { type: 'number', min: -180, max: 180, step: 'any' })}</Field>
        <div className="span2">
          <span className="field-label">Click the map to set the home location</span>
          <LocationPicker lat={form.lat} lon={form.lon} onPick={(lat, lon) => setForm((f) => ({ ...f, lat, lon }))} />
        </div>
        <label className="check span2"><input type="checkbox" checked={form.can_walk} onChange={set('can_walk')} /> The patient can walk</label>
        <label className="check span2">
          <input type="checkbox" checked={form.consent} onChange={set('consent')} required={!family} />
          {family ? 'I consent to these details being shown to disaster responders' : 'The household has consented to these details being stored and shown to responders'}
        </label>
      </div>
      <Notice>{error}</Notice>
      <div className="form-actions"><button className="btn pri" disabled={busy}>{busy ? 'Saving…' : submitLabel}</button></div>
    </form>
  )
}
