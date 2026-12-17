import { useState } from 'react'
import { dateTime, EVENTS } from '../lib/format.js'
import { LevelPill } from '../components/ui.jsx'

export default function History({ alerts, query }) {
  const [kind, setKind] = useState('all')
  const rows = alerts.filter((a) => kind === 'all' || (kind === 'requests' ? !['CHECKIN','POWER_OFF','POWER_ON'].includes(a.event) : ['POWER_OFF','POWER_ON','CHECKIN'].includes(a.event)))
    .filter((a) => !query || `${a.box_id} ${a.event} ${a.household?.address||''}`.toLowerCase().includes(query))
    .sort((a,b)=>Date.parse(b.received_at)-Date.parse(a.received_at))
  return <div className="view"><div className="section-h"><div><div className="eyebrow">Activity record</div><h1>History</h1><div className="sub">Alerts, check-ins and power events recorded by the LifeLine network.</div></div></div>
    <div className="row between history-controls"><div className="seg">{[['all','All events'],['requests','Requests'],['telemetry','Telemetry']].map(([id,label])=><button type="button" className={kind===id?'on':''} onClick={()=>setKind(id)} key={id}>{label}</button>)}</div><span className="muted small">{rows.length} records</span></div>
    <div className="card tbl-wrap"><table className="tbl"><thead><tr><th>Received</th><th>Reference</th><th>Event</th><th>Location</th><th>Status</th><th>Source</th></tr></thead><tbody>{rows.map(a=><tr key={a.id}><td>{dateTime(a.received_at)}</td><td className="mono">{a.box_id} · {a.msg_no}</td><td>{EVENTS[a.event]||a.event}</td><td className="wrap">{a.household?.address||'Location unavailable'}</td><td><LevelPill alert={a}/></td><td>{a.route||'—'}</td></tr>)}{!rows.length&&<tr><td colSpan="6" className="empty">No matching records.</td></tr>}</tbody></table></div>
  </div>
}
