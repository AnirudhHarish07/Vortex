import { useState } from 'react'
import { Field, Notice } from '../components/ui.jsx'
import { api } from '../lib/api.js'
import { EVENTS } from '../lib/format.js'

export default function Resources({ resources, alerts, query, refresh }) {
  const [form, setForm] = useState({ type: '', location: '', available: '1' })
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)

  async function submit(e) {
    e.preventDefault()
    setError(''); setBusy(true)
    try {
      await api.addResource({ type: form.type, location: form.location, available: Number(form.available) })
      setForm({ type: '', location: '', available: '1' })
      refresh()
    } catch (err) { setError(err.message) } finally { setBusy(false) }
  }

  const rows = resources.filter((r) => !query || `${r.type} ${r.location}`.toLowerCase().includes(query))
  const assigned = alerts.flatMap((a) => a.assignments.map((x) => ({ ...x, alert: a })))

  return (
    <div className="view">
      <div className="section-h">
        <div><div className="eyebrow">Response</div><h1>Resources</h1><div className="sub">Ambulances, generators, oxygen cylinders and teams that can be assigned to an alert.</div></div>
      </div>
      <div className="two-col">
        <div>
          <div className="card tbl-wrap">
            <table className="tbl">
              <thead><tr><th>Type</th><th>Location</th><th>Available</th></tr></thead>
              <tbody>
                {!rows.length && <tr><td colSpan="3" className="empty">No resources yet.</td></tr>}
                {rows.map((r) => (
                  <tr key={r.id}>
                    <td>{r.type}</td><td className="wrap">{r.location || '—'}</td>
                    <td><span className={`pill ${r.available > 0 ? 'monitor' : 'now'}`}><span className="pip" />{r.available > 0 ? `${r.available} free` : 'All assigned'}</span></td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <h2 className="subhead">Assignments</h2>
          <div className="card tbl-wrap">
            <table className="tbl">
              <thead><tr><th>Resource</th><th>Household</th><th>Request</th><th>Alert status</th></tr></thead>
              <tbody>
                {!assigned.length && <tr><td colSpan="4" className="empty">Nothing has been assigned yet.</td></tr>}
                {assigned.map((x) => (
                  <tr key={x.id}><td>{x.resource}</td><td className="mono">{x.alert.box_id}</td><td>{EVENTS[x.alert.event]}</td><td>{x.alert.withdrawn ? 'Withdrawn' : x.alert.status}</td></tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
        <div className="card pad">
          <h3 className="form-title">Add a resource</h3>
          <form className="form" onSubmit={submit}>
            <Field label="Type"><input required maxLength={80} value={form.type} onChange={(e) => setForm({ ...form, type: e.target.value })} placeholder="Generator" /></Field>
            <Field label="Location"><input maxLength={200} value={form.location} onChange={(e) => setForm({ ...form, location: e.target.value })} placeholder="T. Nagar depot" /></Field>
            <Field label="Units available"><input required type="number" min="0" step="1" value={form.available} onChange={(e) => setForm({ ...form, available: e.target.value })} /></Field>
            <Notice>{error}</Notice>
            <button className="btn pri" disabled={busy}>Add resource</button>
          </form>
        </div>
      </div>
    </div>
  )
}
