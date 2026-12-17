// Adds made-up Chennai households, resources and alerts for the LifeLine demo.
//   node scripts/seed-demo.js           add demo data (safe to run twice)
//   node scripts/seed-demo.js --reset   remove the demo data and add it again (restarts the countdowns)
import 'dotenv/config'
import { db, ensureSchema } from '../src/database.js'

const now = () => new Date().toISOString()
const past = (minutes) => new Date(Date.now() - minutes * 60_000).toISOString()

const home = (box_id, address, landmark, lat, lon, dependency, can_walk, backup_hours, names, dialysisHours = null) => ({
  box_id, address, floor: 'Ground floor', landmark, lat, lon, dependency, can_walk, backup_hours,
  contact1_name: names[0], contact1_phone: '00000 00001', contact2_name: names[1], contact2_phone: '00000 00002',
  next_dialysis_due: dialysisHours == null ? null : new Date(Date.now() + dialysisHours * 3600_000).toISOString(),
  consent: true, verified: true, updated_at: now(), password_hash: null, must_change_password: true, failed_logins: 0, locked_until: null,
})

const households = [
  home('DEMO-101', '12 Demo Street, T. Nagar', 'Near the bus terminus', 13.0418, 80.2341, 'OXYGEN', false, 3, ['Meena (demo)', 'Ravi (demo)']),
  home('DEMO-102', '48 Sample Road, Velachery', 'Behind the lake', 12.9791, 80.2205, 'OXYGEN', true, 6, ['Karthik (demo)', 'Divya (demo)']),
  home('DEMO-103', '7 Test Avenue, Adyar', 'Opposite the park', 13.0012, 80.2565, 'DIALYSIS', true, 10, ['Farah (demo)', 'Imran (demo)'], 5),
  home('DEMO-104', '3 Mock Lane, Anna Nagar', 'Next to the school', 13.0850, 80.2101, 'WHEELCHAIR', false, 12, ['John (demo)', 'Mary (demo)']),
  home('DEMO-105', '21 Placeholder Cross, Mylapore', 'Near the temple tank', 13.0339, 80.2696, 'VENTILATOR', false, 4, ['Lakshmi (demo)', 'Suresh (demo)']),
  home('DEMO-106', '90 Example Nagar, Guindy', 'Near the metro', 13.0067, 80.2206, 'BEDRIDDEN', false, 8, ['Anitha (demo)', 'Vijay (demo)']),
]

const alert = (box_id, event, minutesAgo, extra = {}) => ({
  box_id, msg_no: 1, event, pressed_at: past(minutesAgo), received_at: past(minutesAgo), route: 'wifi',
  lat: null, lon: null, live: false, mains: null, outage_s: 0, box_batt: 70, remote_batt: 60, age_s: 0,
  status: 'New', withdrawn: false, created_at: now(), ...extra,
})

const alerts = [
  // Demo step 4: two oxygen homes without power, competing for the single generator.
  alert('DEMO-101', 'POWER_OFF', 70, { mains: false, box_batt: 55 }),
  alert('DEMO-102', 'POWER_OFF', 40, { mains: false, box_batt: 82 }),
  alert('DEMO-103', 'DIALYSIS', 15),
  alert('DEMO-104', 'WHEELCHAIR', 25, { route: 'lora', remote_batt: 18 }),
  alert('DEMO-105', 'VENTILATOR', 6, { box_batt: 34 }),
  alert('DEMO-106', 'CHECKIN', 3, { mains: true }),
]

const resources = [
  { type: 'Generator', location: 'Saidapet depot (demo)', available: 1 },
  { type: 'Ambulance', location: 'Royapettah (demo)', available: 2 },
  { type: 'Oxygen cylinder', location: 'Guindy store (demo)', available: 5 },
  { type: 'Rescue boat', location: 'Velachery (demo)', available: 2 },
]

try {
  await ensureSchema()
  const boxes = households.map((h) => h.box_id)
  await db.transaction(async (trx) => {
    if (process.argv.includes('--reset')) {
      const demoResources = trx('resources').select('id').where('location', 'like', '%(demo)')
      await trx('assignments').whereIn('alert_id', trx('alerts').select('id').whereIn('box_id', boxes)).orWhereIn('resource_id', demoResources).del()
      await trx('alerts').whereIn('box_id', boxes).del()
      await trx('households').whereIn('box_id', boxes).del()
      await trx('resources').where('location', 'like', '%(demo)').del()
    }
    await trx('households').insert(households).onConflict('box_id').ignore()
    await trx('alerts').insert(alerts).onConflict(['box_id', 'msg_no']).ignore()
    for (const r of resources) {
      if (!(await trx('resources').where({ type: r.type, location: r.location }).first())) await trx('resources').insert(r)
    }
  })
  console.log(`Demo data ready: ${households.length} households, ${alerts.length} alerts, ${resources.length} resource types.`)
} finally {
  await db.destroy()
}
