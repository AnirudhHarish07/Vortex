// Downloads hospitals, clinics and pharmacies ("medicals"), fire stations, NGOs and essential shops from OpenStreetMap (Overpass API).
//
//   node scripts/import-osm-places.js --bbox 12.85,80.05,13.30,80.35 --out places.json
//   node scripts/import-osm-places.js --bbox 12.85,80.05,13.30,80.35 --db        (also upserts into the backend database)
//
// --bbox is south,west,north,east. Without --db nothing in the database is touched.
// Data (c) OpenStreetMap contributors, ODbL: keep that credit visible wherever it is shown.
import axios from 'axios'
import { writeFile } from 'node:fs/promises'

const args = process.argv.slice(2)
const arg = (name) => { const i = args.indexOf(`--${name}`); return i >= 0 ? args[i + 1] : undefined }
const bbox = (arg('bbox') || '12.85,80.05,13.30,80.35').split(',').map(Number)
if (bbox.length !== 4 || bbox.some((n) => !Number.isFinite(n))) throw new Error('--bbox must be south,west,north,east')
const area = `(${bbox.join(',')})`

const query = `[out:json][timeout:120];
(
  nwr["amenity"="hospital"]${area};
  nwr["amenity"~"^(clinic|doctors)$"]${area};
  nwr["amenity"="pharmacy"]${area};
  nwr["shop"~"^(supermarket|convenience|general|department_store|grocery|wholesale)$"]${area};
  nwr["amenity"="fire_station"]${area};
  nwr["office"="ngo"]${area};
  nwr["amenity"="social_facility"]${area};
);
out center tags;`

function classify(tags) {
  if (tags.amenity === 'hospital') return 'HOSPITAL'
  if (['clinic', 'doctors', 'pharmacy'].includes(tags.amenity)) return 'MEDICAL'
  if (tags.amenity === 'fire_station') return 'FIRE'
  if (tags.office === 'ngo' || tags.amenity === 'social_facility') return 'NGO'
  if (tags.shop) return 'SHOP'
  return null
}

const response = await axios.post(process.env.OVERPASS_URL || 'https://overpass-api.de/api/interpreter', new URLSearchParams({ data: query }), {
  timeout: 150_000, headers: { 'User-Agent': 'vortex-lifeline-import/1.0' },
})

const places = []
for (const el of response.data.elements || []) {
  const tags = el.tags || {}
  const type = classify(tags)
  const lat = el.lat ?? el.center?.lat
  const lon = el.lon ?? el.center?.lon
  if (!type || lat == null || lon == null) continue
  const name = (tags.name || tags['name:en'] || '').trim()
  // Unnamed hospitals and fire stations are still worth showing; unnamed shops are noise.
  if (!name && !['HOSPITAL', 'FIRE'].includes(type)) continue
  const phone = String(tags.phone || tags['contact:phone'] || '').split(';')[0].trim().slice(0, 60)
  places.push({
    osm_id: `${el.type[0]}${el.id}`,
    name: (name || (type === 'HOSPITAL' ? 'Hospital' : 'Fire station')).slice(0, 200),
    type, lat: Number(lat.toFixed(6)), lon: Number(lon.toFixed(6)), phone,
  })
}

const counts = places.reduce((m, p) => ({ ...m, [p.type]: (m[p.type] || 0) + 1 }), {})
console.log(`Found ${places.length} places`, counts)

const out = arg('out')
if (out) { await writeFile(out, JSON.stringify(places), 'utf8'); console.log(`Wrote ${out}`) }

if (args.includes('--db')) {
  const { db, ensureSchema } = await import('../src/database.js')
  await ensureSchema()
  const stamp = new Date().toISOString()
  for (let i = 0; i < places.length; i += 100) {
    const chunk = places.slice(i, i + 100).map((p) => ({ ...p, updated_at: stamp }))
    await db('places').insert(chunk).onConflict('osm_id').merge()
  }
  console.log(`Upserted ${places.length} places into the database`)
  await db.destroy()
}
