import { LevelPill } from '../components/ui.jsx'
import { duration, isActive } from '../lib/format.js'
import { useNow } from '../lib/hooks.js'

export default function Outages({ alerts, query, fetchedAt }) {
  const now = useNow()
  const elapsed = fetchedAt ? Math.max(0, Math.floor((now - fetchedAt) / 1000)) : 0

  // newest power event per box decides whether that home is currently dark
  const latest = new Map()
  for (const a of alerts) {
    if (!['POWER_OFF', 'POWER_ON'].includes(a.event)) continue
    if (!latest.has(a.box_id) || Number(latest.get(a.box_id).msg_no) < Number(a.msg_no)) latest.set(a.box_id, a)
  }
  const dark = [...latest.values()]
    .filter((a) => a.event === 'POWER_OFF' && isActive(a))
    .filter((a) => !query || `${a.box_id} ${a.household?.address || ''}`.toLowerCase().includes(query))
    .sort((a, b) => a.rank - b.rank)

  return (
    <div className="view">
      <div className="section-h">
        <div><div className="eyebrow">Operations</div><h1>Power outages</h1><div className="sub">Homes currently running on backup. Backup hours are declared by the household, so every countdown is an estimate.</div></div>
      </div>
      {!dark.length && <div className="card empty big">No homes are reporting a power cut.</div>}
      <div className="outage-grid">
        {dark.map((a) => {
          const hours = a.household?.backup_hours
          const out = a.outage_s + elapsed
          const left = hours == null ? null : hours * 3600 - out
          const pct = hours ? Math.max(0, Math.min(100, (left / (hours * 3600)) * 100)) : 0
          return (
            <div className="card outage" key={a.box_id}>
              <div className="row between"><b className="mono">{a.box_id}</b><LevelPill alert={a} /></div>
              <div className="muted">{a.household?.address || 'Address unknown'}</div>
              <div className={`countdown mono ${left != null && left <= 0 ? 'out' : ''}`}>{left == null ? 'Unknown' : left <= 0 ? 'Backup exhausted' : duration(left)}</div>
              <div className="meter"><i className={pct <= 25 ? 'crit' : pct <= 50 ? 'warn' : ''} style={{ width: `${pct}%` }} /></div>
              <div className="row between muted small">
                <span>Without power for {duration(out)}</span>
                <span>{hours == null ? 'Backup not declared' : `of ~${hours} h backup`}</span>
              </div>
              <div className="muted small">{a.priority_reason}</div>
            </div>
          )
        })}
      </div>
    </div>
  )
}
