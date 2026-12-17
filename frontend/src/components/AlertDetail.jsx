import { useState } from 'react'
import { api } from '../lib/api.js'
import { EVENTS, LEVELS, STATUSES, dateTime, duration, isActive } from '../lib/format.js'
import { Battery, LevelPill, Notice } from './ui.jsx'

export default function AlertDetail({ alert: a, resources, onChanged, onClose }) {
  const [resourceId, setResourceId] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const h = a.household

  async function run(action) {
    setBusy(true); setError('')
    try { await action(); await onChanged() } catch (e) { setError(e.message) } finally { setBusy(false) }
  }

  const canAssign = isActive(a) && ['New', 'Assigned'].includes(a.status)
  const free = (resources || []).filter((r) => r.available > 0)
  const step = STATUSES.indexOf(a.status)

  return (
    <div className="card detail">
      <div className="card-h">
        <h3>{a.box_id} · {EVENTS[a.event]}</h3>
        <button type="button" className="btn small" onClick={onClose}>Close</button>
      </div>
      <div className="detail-body">
        <div className="row between"><LevelPill alert={a} /><span className="muted mono">Rank #{a.rank} · msg {a.msg_no}</span></div>
        <div className="reason">{a.priority_reason}</div>
        <Notice>{error}</Notice>

        <h4>Status</h4>
        <div className="steps">
          {STATUSES.map((s, i) => (
            <button type="button" key={s} disabled={busy || a.withdrawn || s === a.status}
              className={`step ${i < step ? 'done' : ''} ${i === step ? 'current' : ''}`}
              onClick={() => {
                if (s === 'Closed' && !window.confirm(`Close the ${EVENTS[a.event].toLowerCase()} alert from ${a.box_id}?`)) return
                run(() => api.patchAlert(a.id, { status: s }))
              }}>{s}</button>
          ))}
        </div>

        <h4>Assigned resources</h4>
        {a.assignments.length
          ? <ul className="plain">{a.assignments.map((x) => <li key={x.id}>{x.resource || 'Resource'} <span className="muted">· {x.status}</span></li>)}</ul>
          : <p className="muted">None yet</p>}
        {canAssign && (
          <div className="row">
            <select value={resourceId} onChange={(e) => setResourceId(e.target.value)} aria-label="Resource to assign">
              <option value="">{free.length ? 'Choose a resource…' : 'No resources available'}</option>
              {free.map((r) => <option key={r.id} value={r.id}>{r.type}{r.location ? ` — ${r.location}` : ''} ({r.available} left)</option>)}
            </select>
            <button type="button" className="btn pri" disabled={busy || !resourceId}
              onClick={() => run(async () => { await api.assign(a.id, Number(resourceId)); setResourceId('') })}>Assign</button>
          </div>
        )}

        {isActive(a) && (
          <>
            <h4>Priority override</h4>
            <div className="seg">
              {[null, ...LEVELS].map((l) => (
                <button type="button" key={l || 'auto'} disabled={busy} className={(a.priority_override ?? null) === l ? 'on' : ''}
                  onClick={() => run(() => api.patchAlert(a.id, { priority_override: l }))}>{l || 'Automatic'}</button>
              ))}
            </div>
          </>
        )}

        <h4>Household</h4>
        {!h && <p className="muted">No household is registered for this box. Treated as urgent until confirmed.</p>}
        {h && !h.consent && <p className="muted">{h.verified === false ? 'Unverified request. ' : ''}No consent on record, so details are hidden.</p>}
        {h?.consent && (
          <dl className="kv">
            <dt>Address</dt><dd>{[h.address, h.floor, h.landmark].filter(Boolean).join(', ') || '—'}</dd>
            <dt>Dependency</dt><dd>{h.dependency}</dd>
            <dt>Mobility</dt><dd>{h.can_walk ? 'Can walk' : 'Cannot walk'}</dd>
            <dt>Backup</dt><dd>{h.backup_hours == null ? 'Unknown' : `${h.backup_hours} h (declared estimate)`}</dd>
            {h.next_dialysis_due && <><dt>Dialysis due</dt><dd>{dateTime(h.next_dialysis_due)}</dd></>}
            {[1, 2].map((n) => h[`contact${n}_name`] || h[`contact${n}_phone`] ? (
              <div className="contents" key={n}>
                <dt>Contact {n}</dt>
                <dd>{h[`contact${n}_name`]} {h[`contact${n}_phone`] && <a className="link" href={`tel:${h[`contact${n}_phone`]}`}>{h[`contact${n}_phone`]}</a>}</dd>
              </div>
            ) : null)}
            <dt>Record updated</dt><dd>{dateTime(h.updated_at)}</dd>
          </dl>
        )}

        <h4>Signal</h4>
        <dl className="kv">
          <dt>Pressed</dt><dd>{dateTime(a.pressed_at)}</dd>
          <dt>Received</dt><dd>{dateTime(a.received_at)}</dd>
          <dt>Route</dt><dd>{a.route}</dd>
          <dt>Location</dt>
          <dd>{a.lat != null && a.lon != null
            ? <><a className="link" target="_blank" rel="noreferrer" href={`https://www.google.com/maps?q=${a.lat},${a.lon}`}>{a.lat.toFixed(4)}, {a.lon.toFixed(4)}</a> <span className="muted">{a.live ? 'live GPS' : 'saved'}</span></>
            : 'Unknown'}</dd>
          <dt>Outage</dt><dd>{a.outage_s ? duration(a.outage_s) : 'None reported'}</dd>
        </dl>
        <Battery label="Box battery" value={a.box_batt} />
        <Battery label="Remote battery" value={a.remote_batt} />
      </div>
    </div>
  )
}
