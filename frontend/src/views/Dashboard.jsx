import { useState } from 'react'
import AlertDetail from '../components/AlertDetail.jsx'
import MapView from '../components/MapView.jsx'
import { LevelPill, Notice } from '../components/ui.jsx'
import { EVENTS, ago, duration, isActive, levelOf } from '../lib/format.js'
import { useNow } from '../lib/hooks.js'

const matches = (a, q) => !q || [a.box_id, EVENTS[a.event], a.household?.address, a.household?.landmark, a.priority_reason]
  .some((v) => v && String(v).toLowerCase().includes(q))

export default function Dashboard({ alerts, households, resources, query, fetchedAt, lastSynced, refresh }) {
  const [selectedId, setSelectedId] = useState(null)
  const [level, setLevel] = useState('All')
  const now = useNow()

  const active = alerts.filter(isActive)
  const count = (l) => active.filter((a) => levelOf(a) === l).length
  const outages = new Set(active.filter((a) => a.event === 'POWER_OFF' && levelOf(a) !== 'Monitor').map((a) => a.box_id)).size
  const free = resources.reduce((n, r) => n + r.available, 0)
  const list = active.filter((a) => matches(a, query) && (level === 'All' || levelOf(a) === level))
  const selected = alerts.find((a) => a.id === selectedId)
  const elapsed = fetchedAt ? Math.max(0, Math.floor((now - fetchedAt) / 1000)) : 0

  return (
    <div className="view">
      <div className="section-h">
        <div>
          <div className="eyebrow">Operations · live</div>
          <h1>Disaster Response Brief</h1>
          <div className="sub">
            {households.length} registered households · {active.length} active alerts · last synced {lastSynced ? ago(lastSynced, now) : 'never'}
          </div>
        </div>
        <div className="actions">
          <button type="button" className="btn" onClick={refresh}>Refresh</button>
          <a className="btn pri" href="#/households">Register household</a>
        </div>
      </div>

      <div className="kpi-grid">
        <div className="kpi crit"><div className="label">Now</div><div className="val">{count('Now')}</div><div className="delta">Needs help immediately</div></div>
        <div className="kpi warn"><div className="label">Soon</div><div className="val">{count('Soon')}</div><div className="delta">Backup time running</div></div>
        <div className="kpi ok"><div className="label">Monitor</div><div className="val">{count('Monitor')}</div><div className="delta">Check-ins, power restored</div></div>
        <div className="kpi"><div className="label">Homes without power</div><div className="val">{outages}</div><div className="delta">Active power-cut alerts</div></div>
        <div className="kpi"><div className="label">Resources available</div><div className="val">{free}</div><div className="delta">Across {resources.length} resource types</div></div>
      </div>

      <div className={`command ${selected ? 'with-detail' : ''}`}>
        <div className="card map-card">
          <div className="card-h"><h3>Live map</h3></div>
          <MapView alerts={alerts} households={households} selectedId={selectedId} onSelect={setSelectedId} />
        </div>
        <div className="card queue">
          <div className="card-h">
            <h3>Priority queue</h3>
            <div className="seg">
              {['All', 'Now', 'Soon', 'Monitor'].map((l) => <button type="button" key={l} className={l === level ? 'on' : ''} onClick={() => setLevel(l)}>{l}</button>)}
            </div>
          </div>
          <div className="queue-list">
            {!list.length && <div className="empty">{active.length ? 'No alerts match this filter.' : 'No active alerts.'}</div>}
            {list.map((a) => (
              <button type="button" key={a.id} className={`queue-item ${levelOf(a).toLowerCase()} ${a.id === selectedId ? 'sel' : ''}`} onClick={() => setSelectedId(a.id)}>
                <span className="rank">#{a.rank}</span>
                <span className="qi-main">
                  <span className="qi-top"><b>{EVENTS[a.event]}</b><span className="mono muted">{a.box_id}</span><LevelPill alert={a} /></span>
                  <span className="qi-reason">{a.priority_reason}</span>
                  {a.household?.address && <span className="qi-addr">{a.household.address}</span>}
                  <span className="qi-meta">
                    {a.time_to_spare_s != null && <SpareTime alert={a} elapsed={elapsed} />}
                    <span>{ago(a.pressed_at, now)}</span>
                    <span>{a.route}</span>
                    <span>{a.status}</span>
                  </span>
                </span>
              </button>
            ))}
          </div>
        </div>
        {selected && <AlertDetail key={selected.id} alert={selected} resources={resources} onChanged={refresh} onClose={() => setSelectedId(null)} />}
      </div>
      {!resources.length && <Notice kind="info">No resources have been added yet. Add ambulances or generators on the <a className="link" href="#/resources">Resources</a> page before assigning help.</Notice>}
    </div>
  )
}

export function SpareTime({ alert: a, elapsed = 0 }) {
  if (a.time_to_spare_s == null) return <span>—</span>
  // only runs down while the home is actually without mains power
  const draining = a.event === 'POWER_OFF' || a.mains === false || a.mains === 0
  const s = a.time_to_spare_s - (draining ? elapsed : 0)
  return <span className={`mono spare ${s <= 0 ? 'out' : ''}`}>{s <= 0 ? `${duration(s)} overdue` : `${duration(s)} to spare`}</span>
}
