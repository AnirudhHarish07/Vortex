import { useState } from 'react'
import AlertDetail from '../components/AlertDetail.jsx'
import MapView from '../components/MapView.jsx'

export default function MapPage({ alerts, households, resources, refresh }) {
  const [selectedId, setSelectedId] = useState(null)
  const selected = alerts.find((a) => a.id === selectedId)
  return (
    <div className="view full">
      <div className={`map-page ${selected ? 'with-detail' : ''}`}>
        <div className="card map-card"><MapView alerts={alerts} households={households} selectedId={selectedId} onSelect={setSelectedId} /></div>
        {selected && <AlertDetail key={selected.id} alert={selected} resources={resources} onChanged={refresh} onClose={() => setSelectedId(null)} />}
      </div>
    </div>
  )
}
