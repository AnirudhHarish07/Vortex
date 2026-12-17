import { useMemo } from 'react'
import { dateTime } from '../lib/format.js'

export default function Devices({ alerts, households }) {
  const devices = useMemo(() => households.map((home) => {
    const feed = alerts.filter((a) => a.box_id === home.box_id).sort((a, b) => Number(b.msg_no) - Number(a.msg_no))
    const latest = feed[0]
    return { home, latest, online: latest && Date.now() - Date.parse(latest.received_at) < 30 * 60_000 }
  }), [alerts, households])
  const online = devices.filter((d) => d.online).length
  return <div className="view">
    <div className="section-h"><div><div className="eyebrow">Network health</div><h1>Devices</h1><div className="sub">Household boxes and the latest signal reported to the command centre.</div></div><span className="pill monitor">{online} reporting · {devices.length} registered</span></div>
    <div className="device-summary"><div className="card pad"><span className="muted small">REGISTERED BOXES</span><strong>{devices.length}</strong></div><div className="card pad"><span className="muted small">RECENT SIGNAL</span><strong>{online}</strong></div><div className="card pad"><span className="muted small">NEEDS CHECK</span><strong>{devices.length-online}</strong></div></div>
    <div className="card device-network"><div className="card-h"><h3>Mesh topology · observed links</h3><span className="muted small">Connectivity is inferred from recent packets</span></div><div className="mesh-grid">{devices.map(({home, online: live}) => <article className="mesh-node" key={home.box_id}><span className={`mesh-dot ${live?'online':''}`} /><b className="mono">{home.box_id}</b><span className="muted small">{home.address || 'Location not provided'}</span><span className={`pill ${live?'monitor':'closed'}`}>{live?'Reporting':'No recent signal'}</span></article>)}{!devices.length&&<div className="empty">No registered devices yet.</div>}</div></div>
    <div className="card tbl-wrap"><table className="tbl"><thead><tr><th>Device</th><th>Last event</th><th>Signal received</th><th>Battery</th><th>Route</th><th>Health</th></tr></thead><tbody>{devices.map(({home,latest,online:live})=><tr key={home.box_id}><td className="mono">{home.box_id}</td><td>{latest?.event || '—'}</td><td>{latest ? dateTime(latest.received_at):'No packets'}</td><td>{latest?.box_batt == null?'—':`${latest.box_batt}%`}</td><td>{latest?.route || '—'}</td><td><span className={`pill ${live?'monitor':'closed'}`}>{live?'Online':'Check device'}</span></td></tr>)}</tbody></table></div>
  </div>
}
