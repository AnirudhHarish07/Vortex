// Sends simulated box button presses to the running backend, then checks that the API returns them.
//   npm run simulate                  register SIM- households and send the alerts, one every 2 seconds
//   npm run simulate -- --delay=5     same, one every 5 seconds
//   npm run simulate -- --clean       delete the SIM- households and their alerts again
// Signs in with BOOTSTRAP_SUPERADMIN_USERNAME / BOOTSTRAP_SUPERADMIN_PASSWORD from .env.
// Alerts go through /api/receiver/packet, the same route the USB LoRa receiver uses.
import 'dotenv/config'

const base = (process.env.SIM_API_URL || `http://127.0.0.1:${process.env.PORT || 4000}`).replace(/\/$/, '')
const delayArg = process.argv.find((a) => a.startsWith('--delay='))
const delayMs = (delayArg ? Number(delayArg.split('=')[1]) : 2) * 1000

const home = (box_id, address, lat, lon, dependency, can_walk, backup_hours) => ({
  box_id, address, lat, lon, dependency, can_walk, backup_hours, consent: true,
  floor: 'Ground floor', landmark: 'Simulated location',
  contact1_name: 'Sim Contact', contact1_phone: '00000 00000',
})

const households = [
  home('SIM-001', '1 Simulated St, T. Nagar', 13.0418, 80.2341, 'VENTILATOR', false, 4),
  home('SIM-002', '2 Simulated Rd, Velachery', 12.9791, 80.2205, 'OXYGEN', true, 3),
  home('SIM-003', '3 Simulated Ave, Adyar', 13.0012, 80.2565, 'DIALYSIS', true, 10),
  home('SIM-004', '4 Simulated Ln, Anna Nagar', 13.0850, 80.2101, 'WHEELCHAIR', false, 12),
  home('SIM-005', '5 Simulated Cross, Mylapore', 13.0339, 80.2696, 'OXYGEN', false, 2),
]

const press = (box, event, mains, outage, batt) => {
  const h = households.find((x) => x.box_id === box)
  return { box, event, mains, outage, batt, lat: h.lat, lon: h.lon }
}

const presses = [
  press('SIM-001', 'VENTILATOR', 0, 1800, 34),
  press('SIM-002', 'OXYGEN', 0, 3600, 55),
  press('SIM-003', 'DIALYSIS', 1, 0, 81),
  press('SIM-004', 'WHEELCHAIR', 1, 0, 67),
  press('SIM-005', 'EVACUATE', 0, 5400, 19),
  press('SIM-002', 'POWER_OFF', 0, 3660, 52),
]

async function api(path, { token, body } = {}) {
  const res = await fetch(base + path, {
    method: body ? 'POST' : 'GET',
    headers: { 'content-type': 'application/json', ...(token && { authorization: `Bearer ${token}` }) },
    body: body && JSON.stringify(body),
    signal: AbortSignal.timeout(20_000),
  }).catch((e) => { throw new Error(`Cannot reach ${base} (${e.cause?.code || e.message}). Is the backend running? Start it with: npm run dev`) })
  const data = await res.json().catch(() => ({}))
  if (!res.ok) throw new Error(`${path} failed with ${res.status}: ${data.error || res.statusText}`)
  return data
}

async function clean() {
  const { db } = await import('../src/database.js')
  const boxes = households.map((h) => h.box_id)
  try {
    await db.transaction(async (trx) => {
      const ids = (await trx('alerts').select('id').whereIn('box_id', boxes)).map((a) => a.id)
      const held = await trx('assignments').whereIn('alert_id', ids).where({ status: 'Assigned' })
      for (const a of held) await trx('resources').where({ id: a.resource_id }).increment('available', 1)
      await trx('assignments').whereIn('alert_id', ids).del()
      const alerts = await trx('alerts').whereIn('box_id', boxes).del()
      const homes = await trx('households').whereIn('box_id', boxes).del()
      console.log(`Deleted ${alerts} simulated alerts and ${homes} simulated households.`)
    })
  } finally {
    await db.destroy()
  }
}

async function run() {
  if (!Number.isFinite(delayMs) || delayMs < 0) throw new Error('--delay must be a number of seconds')
  const username = process.env.BOOTSTRAP_SUPERADMIN_USERNAME
  const password = process.env.BOOTSTRAP_SUPERADMIN_PASSWORD
  if (!username || !password) throw new Error('Set BOOTSTRAP_SUPERADMIN_USERNAME and BOOTSTRAP_SUPERADMIN_PASSWORD in backend/.env')

  console.log(`Backend: ${base}`)
  const { access_token: token } = await api('/api/login', { body: { username, password } })
  console.log(`Signed in as ${username}\n`)

  for (const h of households) {
    await api('/api/households', { token, body: h })
    console.log(`  registered ${h.box_id}  ${h.address}`)
  }

  console.log('\nSending button presses. Watch http://localhost:3000\n')
  const sent = []
  let msg = Math.floor(Date.now() / 1000)
  for (const p of presses) {
    const line = ['BOX', p.box, ++msg, p.event, 0, p.mains, p.outage, p.lat, p.lon, 1, p.batt].join('|')
    const result = await api('/api/receiver/packet', { token, body: { line } })
    sent.push({ ...p, id: result.id })
    console.log(`  ${p.box}  ${p.event.padEnd(10)}  batt ${p.batt}%  ->  saved as alert #${result.id}`)
    await new Promise((r) => setTimeout(r, delayMs))
  }

  const feed = await api('/api/alerts', { token })
  console.log('\nChecking what the backend returns to the frontend:\n')
  let missing = 0
  for (const s of sent) {
    const found = feed.find((a) => String(a.id) === String(s.id))
    if (!found) missing++
    console.log(found
      ? `  OK       #${s.id}  ${s.box}  ${s.event.padEnd(10)}  rank ${found.rank}  ${found.priority_reason}`
      : `  MISSING  #${s.id}  ${s.box}  ${s.event}`)
  }
  console.log(`\n${sent.length - missing}/${sent.length} alerts received and returned.`)
  console.log('When you are done, remove them with: npm run simulate -- --clean')
  if (missing) process.exitCode = 1
}

try {
  await (process.argv.includes('--clean') ? clean() : run())
} catch (e) {
  console.error(`\nError: ${e.message}`)
  process.exitCode = 1
}
