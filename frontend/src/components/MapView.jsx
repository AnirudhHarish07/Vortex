import { useEffect, useRef, useState } from 'react'
import { CircleMarker, MapContainer, TileLayer, Tooltip, useMap, useMapEvents } from 'react-leaflet'
import 'leaflet/dist/leaflet.css'
import { EVENTS, isActive, levelOf } from '../lib/format.js'

const COLORS = { Now: '#e5484d', Soon: '#f59e0b', Monitor: '#22c55e', Home: '#60a5fa' }
const CHENNAI = [13.0475, 80.2090]
const located = (x) => x.lat != null && x.lon != null

function Fit({ points, focus }) {
  const map = useMap()
  const done = useRef(false)
  useEffect(() => {
    if (done.current || !points.length) return
    done.current = true
    if (points.length === 1) map.setView(points[0], 14)
    else map.fitBounds(points, { padding: [50, 50], maxZoom: 14 })
  }, [map, points])
  const lat = focus?.lat, lon = focus?.lon
  useEffect(() => {
    if (lat != null && lon != null) map.flyTo([lat, lon], Math.max(map.getZoom(), 14), { duration: 0.6 })
  }, [map, focus?.id, lat, lon])
  useEffect(() => {
    const ro = new ResizeObserver(() => map.invalidateSize())
    ro.observe(map.getContainer())
    return () => ro.disconnect()
  }, [map])
  return null
}

function Tiles({ onState }) {
  return (
    <TileLayer
      attribution="&copy; OpenStreetMap contributors"
      url="https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png"
      eventHandlers={{ tileload: () => onState(false), tileerror: () => onState(true) }}
    />
  )
}

export default function MapView({ alerts, households = [], selectedId, onSelect }) {
  const [offline, setOffline] = useState(false)
  // one marker per box: alerts arrive ranked, so the first active one is the most urgent
  const seen = new Set()
  const pins = alerts.filter((a) => isActive(a) && located(a) && !seen.has(a.box_id) && seen.add(a.box_id))
  const quiet = households.filter((h) => located(h) && !seen.has(h.box_id))
  const points = [...pins, ...quiet].map((p) => [p.lat, p.lon])
  const focus = alerts.find((a) => a.id === selectedId)

  return (
    <div className="map-wrap">
      <MapContainer center={CHENNAI} zoom={11} className="map">
        <Tiles onState={setOffline} />
        <Fit points={points} focus={focus} />
        {quiet.map((h) => (
          <CircleMarker key={`h-${h.box_id}`} center={[h.lat, h.lon]} radius={6}
            pathOptions={{ color: '#fff', weight: 1.5, fillColor: COLORS.Home, fillOpacity: 0.85 }}>
            <Tooltip>{h.box_id} · registered, no active alert</Tooltip>
          </CircleMarker>
        ))}
        {pins.map((a) => {
          const level = levelOf(a)
          return (
            <CircleMarker key={`a-${a.id}`} center={[a.lat, a.lon]} radius={a.id === selectedId ? 14 : 10}
              pathOptions={{ color: '#fff', weight: 2, fillColor: COLORS[level], fillOpacity: 0.9, className: level === 'Now' ? 'pin-now' : '' }}
              eventHandlers={{ click: () => onSelect?.(a.id) }}>
              <Tooltip>#{a.rank} {a.box_id} · {EVENTS[a.event]} · {level}</Tooltip>
            </CircleMarker>
          )
        })}
      </MapContainer>
      {offline && <div className="map-note">Map tiles unavailable (offline). Pins still show; use the ranked list for addresses.</div>}
      <div className="map-legend">
        {Object.entries(COLORS).map(([k, c]) => <span key={k}><i style={{ background: c }} />{k === 'Home' ? 'Registered' : k}</span>)}
      </div>
    </div>
  )
}

function Click({ onPick }) {
  useMapEvents({ click: (e) => onPick(+e.latlng.lat.toFixed(5), +e.latlng.lng.toFixed(5)) })
  return null
}

export function LocationPicker({ lat, lon, onPick }) {
  const has = lat !== '' && lon !== '' && Number.isFinite(+lat) && Number.isFinite(+lon) && Math.abs(lat) <= 90 && Math.abs(lon) <= 180
  return (
    <div className="map-wrap picker">
      <MapContainer center={has ? [+lat, +lon] : CHENNAI} zoom={has ? 14 : 11} className="map">
        <Tiles onState={() => {}} />
        <Click onPick={onPick} />
        {has && <CircleMarker center={[+lat, +lon]} radius={9} pathOptions={{ color: '#fff', weight: 2, fillColor: COLORS.Now, fillOpacity: 0.9 }} />}
      </MapContainer>
    </div>
  )
}
