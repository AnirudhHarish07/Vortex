import { useState } from 'react'
import AlertDetail from '../components/AlertDetail.jsx'
import { LevelPill, Modal } from '../components/ui.jsx'
import { EVENTS, dateTime, isActive } from '../lib/format.js'

const TABS = {
  All: () => true,
  Active: isActive,
  Closed: (a) => a.status === 'Closed',
  Withdrawn: (a) => a.withdrawn || a.event === 'CANCEL',
}

export default function Alerts({ alerts, resources, query, refresh }) {
  const [tab, setTab] = useState('All')
  const [selectedId, setSelectedId] = useState(null)
  const [close] = useState(() => () => setSelectedId(null))
  const rows = alerts
    .filter(TABS[tab])
    .filter((a) => !query || [a.box_id, EVENTS[a.event], a.status, a.route].some((v) => v.toLowerCase().includes(query)))
    .sort((a, b) => Date.parse(b.received_at) - Date.parse(a.received_at) || b.id - a.id)
  const selected = alerts.find((a) => a.id === selectedId)

  return (
    <div className="view">
      <div className="section-h">
        <div><div className="eyebrow">Operations</div><h1>Alert history</h1><div className="sub">Every press and device event. Cancelled alerts stay here.</div></div>
        <div className="seg">{Object.keys(TABS).map((t) => <button type="button" key={t} className={t === tab ? 'on' : ''} onClick={() => setTab(t)}>{t}</button>)}</div>
      </div>
      <div className="card tbl-wrap">
        <table className="tbl">
          <thead><tr><th>Received</th><th>Box</th><th>Event</th><th>Priority</th><th>Status</th><th>Route</th><th>Reason</th><th /></tr></thead>
          <tbody>
            {!rows.length && <tr><td colSpan="8" className="empty">No alerts here.</td></tr>}
            {rows.map((a) => (
              <tr key={a.id}>
                <td>{dateTime(a.received_at)}</td>
                <td className="mono">{a.box_id}</td>
                <td>{EVENTS[a.event]}</td>
                <td><LevelPill alert={a} /></td>
                <td>{a.status}</td>
                <td className="mono">{a.route}</td>
                <td className="wrap">{a.priority_reason}</td>
                <td><button type="button" className="btn small" onClick={() => setSelectedId(a.id)}>Open</button></td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      {selected && (
        <Modal title="Alert details" onClose={close}>
          <AlertDetail alert={selected} resources={resources} onChanged={refresh} onClose={close} />
        </Modal>
      )}
    </div>
  )
}
