import MapView from '../components/MapView.jsx'

export default function Coverage({ households, alerts }) {
  const located = households.filter((h) => h.lat != null && h.lon != null).length
  const consented = households.filter((h) => h.consent).length
  const activeBoxes = new Set(alerts.filter((a) => !a.withdrawn && a.status !== 'Closed').map((a) => a.box_id)).size
  return <div className="view"><div className="section-h"><div><div className="eyebrow">Coverage</div><h1>Registered households</h1><div className="sub">Geographic coverage and registration status across the response area.</div></div><a className="btn pri" href="#/households">Register household</a></div>
    <div className="kpi-grid coverage-kpis"><div className="kpi"><div className="label">Registered homes</div><div className="val">{households.length}</div><div className="delta">Household records in the system</div></div><div className="kpi ok"><div className="label">Mapped</div><div className="val">{located}</div><div className="delta">Homes with location coordinates</div></div><div className="kpi warn"><div className="label">Consent recorded</div><div className="val">{consented}</div><div className="delta">Details available to responders</div></div><div className="kpi crit"><div className="label">Active requests</div><div className="val">{activeBoxes}</div><div className="delta">Households needing response</div></div></div>
    <div className="card coverage-map"><div className="card-h"><h3>Sector coverage map</h3><span className="muted small">Registered locations and active alerts</span></div><MapView alerts={alerts} households={households}/></div>
  </div>
}
