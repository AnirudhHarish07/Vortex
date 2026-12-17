// Generates a simulated LifeLine dataset: boxes (button ids) with GPS locations and button-press events.
//   node scripts/generate-dataset.js                         20 boxes, 100 events -> data/simulated-alerts.json + .csv
//   node scripts/generate-dataset.js --boxes=50 --events=500 --seed=7
//   node scripts/generate-dataset.js --send                  also register the boxes and post the events to a backend
//   node scripts/generate-dataset.js --send --url=https://vortex-pgfo.onrender.com
// --send signs in with SIM_USERNAME / SIM_PASSWORD, or BOOTSTRAP_SUPERADMIN_USERNAME / _PASSWORD from .env.
// Events go through /api/receiver/packet (same route as the USB LoRa receiver). Box ids start with SIM-.
import 'dotenv/config'
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const arg = (name, fallback) => {
  const hit = process.argv.find((a) => a.startsWith(`--${name}=`))
  return hit ? hit.split('=').slice(1).join('=') : fallback
}
const boxCount = Number(arg('boxes', 20))
const eventCount = Number(arg('events', 100))
const seed = Number(arg('seed', 42))
const spanMinutes = Number(arg('span', 180)) // events are spread over the last N minutes
const base = (arg('url', process.env.SIM_API_URL || `http://127.0.0.1:${process.env.PORT || 4000}`)).replace(/\/$/, '')
const send = process.argv.includes('--send')
for (const [n, v] of [['boxes', boxCount], ['events', eventCount], ['span', spanMinutes]]) {
  if (!Number.isInteger(v) || v < 1) throw new Error(`--${n} must be a positive whole number`)
}

// Small seeded random generator so the same --seed always gives the same dataset.
let state = seed >>> 0
const rand = () => { state = (state + 0x6d2b79f5) >>> 0; let t = state; t = Math.imul(t ^ (t >>> 15), t | 1); t ^= t + Math.imul(t ^ (t >>> 7), t | 61); return ((t ^ (t >>> 14)) >>> 0) / 4294967296 }
const between = (lo, hi) => lo + rand() * (hi - lo)
const pick = (list) => list[Math.floor(rand() * list.length)]
const round = (n, d) => Number(n.toFixed(d))

// Areas of Chennai: name, centre latitude, centre longitude. Each box is placed within ~1.5 km of one.
const areas = [
  ['T. Nagar', 13.0418, 80.2341], ['Velachery', 12.9791, 80.2205], ['Adyar', 13.0012, 80.2565],
  ['Anna Nagar', 13.0850, 80.2101], ['Mylapore', 13.0339, 80.2696], ['Guindy', 13.0067, 80.2206],
  ['Tambaram', 12.9249, 80.1000], ['Porur', 13.0382, 80.1565], ['Perambur', 13.1180, 80.2330],
]
const dependencies = ['VENTILATOR', 'OXYGEN', 'DIALYSIS', 'WHEELCHAIR', 'BEDRIDDEN']
// Button id on the device -> event name sent to the backend.
const buttons = { V: 'VENTILATOR', D: 'DIALYSIS', O: 'OXYGEN', W: 'WHEELCHAIR', E: 'EVACUATE', C: 'CANCEL' }
const eventForDependency = { VENTILATOR: 'V', OXYGEN: 'O', DIALYSIS: 'D', WHEELCHAIR: 'W', BEDRIDDEN: 'E' }

const boxes = Array.from({ length: boxCount }, (_, i) => {
  const [area, lat, lon] = pick(areas)
  const dependency = pick(dependencies)
  return {
    box_id: `SIM-${String(i + 1).padStart(3, '0')}`,
    address: `${Math.floor(between(1, 99))} Simulated St, ${area}`,
    lat: round(lat + between(-0.012, 0.012), 6),
    lon: round(lon + between(-0.012, 0.012), 6),
    dependency,
    can_walk: dependency === 'WHEELCHAIR' || dependency === 'BEDRIDDEN' ? false : rand() < 0.6,
    backup_hours: Math.floor(between(2, 13)),
    battery: Math.floor(between(25, 100)), // starting battery %, drains as the box presses buttons
  }
})

// Events: each box has mains power on or off for the whole run (outage = power cut), plus its own message counter.
const outageStart = new Map(boxes.filter(() => rand() < 0.5).map((b) => [b.box_id, between(0, spanMinutes * 0.6)]))
const counters = new Map()
const startMs = Date.now() - spanMinutes * 60_000
const events = Array.from({ length: eventCount }, () => {
  const box = pick(boxes)
  const minute = between(0, spanMinutes)
  const cutAt = outageStart.get(box.box_id)
  const outage = cutAt !== undefined && minute >= cutAt
  // Mostly the box's own button; sometimes a different one, a cancel, or an evacuate request.
  const roll = rand()
  const button = roll < 0.65 ? eventForDependency[box.dependency] : roll < 0.8 ? 'E' : roll < 0.9 ? 'C' : pick(['V', 'D', 'O', 'W'])
  const drain = outage ? (minute - cutAt) * 0.12 : 0
  return {
    minute,
    box,
    button,
    outage,
    outage_s: outage ? Math.round((minute - cutAt) * 60) : 0,
    batt: Math.max(3, Math.round(box.battery - drain - between(0, 3))),
  }
}).sort((a, b) => a.minute - b.minute).map((e) => {
  const msg_no = (counters.get(e.box.box_id) ?? 0) + 1
  counters.set(e.box.box_id, msg_no)
  const gpsFix = rand() < 0.92 // sometimes the box has no GPS fix
  return {
    box_id: e.box.box_id,
    msg_no,
    button_id: e.button,
    event: buttons[e.button],
    pressed_at: new Date(startMs + e.minute * 60_000).toISOString(),
    lat: gpsFix ? round(e.box.lat + between(-0.0003, 0.0003), 6) : null,
    lon: gpsFix ? round(e.box.lon + between(-0.0003, 0.0003), 6) : null,
    gps_fix: gpsFix,
    mains: e.outage ? 0 : 1,
    outage_s: e.outage_s,
    box_batt: e.batt,
    dependency: e.box.dependency,
    address: e.box.address,
  }
})

// Write files
const outDir = path.join(path.dirname(fileURLToPath(import.meta.url)), '..', 'data')
fs.mkdirSync(outDir, { recursive: true })
fs.writeFileSync(path.join(outDir, 'simulated-alerts.json'), JSON.stringify({ seed, boxes, events }, null, 2))
const cols = Object.keys(events[0])
const csv = [cols.join(','), ...events.map((e) => cols.map((c) => JSON.stringify(e[c] ?? '')).join(','))].join('\n')
fs.writeFileSync(path.join(outDir, 'simulated-alerts.csv'), csv + '\n')
console.log(`Wrote ${boxes.length} boxes and ${events.length} events (seed ${seed}) to ${path.relative(process.cwd(), outDir) || '.'}/simulated-alerts.json and .csv`)
console.table(events.slice(0, 5).map(({ address, dependency, ...rest }) => rest))

// Optionally send to a backend
async function api(route, { token, body } = {}) {
  const res = await fetch(base + route, {
    method: body ? 'POST' : 'GET',
    headers: { 'content-type': 'application/json', ...(token && { authorization: `Bearer ${token}` }) },
    body: body && JSON.stringify(body),
    signal: AbortSignal.timeout(60_000), // Render's free tier can take ~1 minute to wake up
  }).catch((e) => { throw new Error(`Cannot reach ${base} (${e.cause?.code || e.message})`) })
  const data = await res.json().catch(() => ({}))
  if (!res.ok) throw new Error(`${route} failed with ${res.status}: ${data.error || res.statusText}`)
  return data
}

if (send) {
  const username = process.env.SIM_USERNAME || process.env.BOOTSTRAP_SUPERADMIN_USERNAME
  const password = process.env.SIM_PASSWORD || process.env.BOOTSTRAP_SUPERADMIN_PASSWORD
  if (!username || !password) throw new Error('Set SIM_USERNAME and SIM_PASSWORD (or the BOOTSTRAP_SUPERADMIN_* values) first')
  console.log(`\nSending to ${base}`)
  const { access_token: token } = await api('/api/login', { body: { username, password } })
  for (const b of boxes) {
    await api('/api/households', { token, body: {
      box_id: b.box_id, address: b.address, lat: b.lat, lon: b.lon, dependency: b.dependency,
      can_walk: b.can_walk, backup_hours: b.backup_hours, consent: true, floor: 'Ground floor',
      landmark: 'Simulated location', contact1_name: 'Sim Contact', contact1_phone: '00000 00000',
    } })
  }
  console.log(`Registered ${boxes.length} boxes`)
  let saved = 0
  const epoch = Math.floor(Date.now() / 1000)
  for (const e of events) {
    // BOX|box|msg|event|0|mains|outage|lat|lon|gpsFix|batt
    const line = ['BOX', e.box_id, epoch + e.msg_no, e.event, 0, e.mains, e.outage_s, e.lat ?? 0, e.lon ?? 0, e.gps_fix ? 1 : 0, e.box_batt].join('|')
    const result = await api('/api/receiver/packet', { token, body: { line } })
    if (result.saved) saved++
  }
  console.log(`Sent ${events.length} events, ${saved} saved. Open the dashboard to see them.`)
}
