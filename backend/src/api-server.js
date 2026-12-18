// Vortex LifeLine backend, adapted to the Agesi Express service structure.
import 'dotenv/config'
import express from 'express'
import cors from 'cors'
import helmet from 'helmet'
import { rateLimit } from 'express-rate-limit'
import jwt from 'jsonwebtoken'
import bcrypt from 'bcryptjs'
import crypto from 'node:crypto'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { db, ensureSchema } from './database.js'

const app = express()
const port = Number(process.env.PORT) || 4000
const secret = process.env.JWT_SECRET || crypto.randomBytes(32).toString('hex')
const events = new Set(['VENTILATOR', 'DIALYSIS', 'OXYGEN', 'WHEELCHAIR', 'EVACUATE', 'CANCEL', 'POWER_OFF', 'POWER_ON', 'CHECKIN'])
const overrideLevels = new Map([['Now', 0], ['Soon', 1], ['Monitor', 2]])
const statuses = new Set(['New', 'Assigned', 'Reached', 'Closed'])
const codes = { V: 'VENTILATOR', D: 'DIALYSIS', O: 'OXYGEN', W: 'WHEELCHAIR', C: 'CANCEL', E: 'EVACUATE' }
const deviceTokens = JSON.parse(process.env.DEVICE_TOKENS || '{}')
const travelMinutes = Number(process.env.DEFAULT_TRAVEL_MINUTES ?? 30)
if (!Number.isFinite(travelMinutes) || travelMinutes < 0) throw new Error('DEFAULT_TRAVEL_MINUTES must be non-negative')
const here = path.dirname(fileURLToPath(import.meta.url))

app.set('trust proxy', 1)
app.disable('x-powered-by')
app.use(helmet({ contentSecurityPolicy: false, crossOriginEmbedderPolicy: false }))
app.use(cors({ origin: (process.env.ALLOWED_ORIGINS || 'http://localhost:3000,http://localhost:4000').split(',').map((x) => x.trim()), credentials: false }))
app.use(express.json({ limit: '32kb' }))
app.use('/static', express.static(path.join(here, 'static')))

const loginLimiter = rateLimit({ windowMs: 60_000, limit: 5, standardHeaders: true, legacyHeaders: false })
const now = () => new Date().toISOString()
const audit = (actor, action, target, connection = db) => connection('audit_log').insert({ actor, action, target: String(target), time: now() })
const safeEqual = (a, b) => {
  const left = Buffer.from(String(a)); const right = Buffer.from(String(b))
  return left.length === right.length && crypto.timingSafeEqual(left, right)
}

async function seedSuperAdmin() {
  const username = process.env.BOOTSTRAP_SUPERADMIN_USERNAME
  const password = process.env.BOOTSTRAP_SUPERADMIN_PASSWORD
  if (!username || !password) return
  if (await db('users').where({ username }).first()) return
  await db('users').insert({ username, role: 'super_admin', password_hash: await bcrypt.hash(password, 12), active: true })
    .onConflict('username').ignore()
}

function auth(req, res, next) {
  const token = (req.get('authorization') || '').replace(/^Bearer\s+/i, '')
  if (!token) return res.status(401).json({ error: 'Authentication required' })
  try {
    req.claims = jwt.verify(token, secret)
    next()
  } catch {
    return res.status(401).json({ error: 'Invalid or expired token' })
  }
}

async function loadUser(req, res, next) {
  try {
    if (req.claims.kind === 'family') {
      const household = await db('households').where({ box_id: req.claims.box_id }).first()
      if (!household) return res.status(401).json({ error: 'Household account no longer exists' })
      if (household.must_change_password && !(req.method === 'PATCH' && req.path === `/api/households/${household.box_id}`)) {
        return res.status(403).json({ error: 'Change the temporary password before continuing' })
      }
      req.user = { role: 'family', username: household.box_id, box_id: household.box_id, mustChangePassword: Boolean(household.must_change_password) }
    } else {
      const user = await db('users').where({ id: req.claims.sub }).first()
      if (!user || !user.active) return res.status(401).json({ error: 'Account is inactive' })
      req.user = { role: user.role, username: user.username, id: user.id }
    }
    next()
  } catch (error) { next(error) }
}

const signedIn = [auth, loadUser]
function responder(req, res, next) {
  if (!['responder', 'admin', 'super_admin'].includes(req.user.role)) return res.status(403).json({ error: 'Responder account required' })
  next()
}
function ownHousehold(req, boxId) {
  return req.user.role !== 'family' || req.user.box_id === boxId
}
function publicHousehold(h, includeUnconsented = false) {
  if (!h) return null
  if (!includeUnconsented && !h.consent) return { box_id: h.box_id, consent: false, verified: false, updated_at: h.updated_at }
  const { box_id, address, floor, landmark, lat, lon, contact1_name, contact1_phone, contact2_name, contact2_phone, dependency, can_walk, backup_hours, next_dialysis_due, consent, verified, updated_at } = h
  return { box_id, address, floor, landmark, lat, lon, contact1_name, contact1_phone, contact2_name, contact2_phone, dependency, can_walk: Boolean(can_walk), backup_hours, next_dialysis_due, consent: Boolean(consent), verified: Boolean(verified), updated_at }
}

const householdFields = ['address', 'floor', 'landmark', 'lat', 'lon', 'contact1_name', 'contact1_phone',
  'contact2_name', 'contact2_phone', 'dependency', 'can_walk', 'backup_hours', 'next_dialysis_due', 'consent']
const pickHousehold = (body) => Object.fromEntries(householdFields.filter((key) => Object.hasOwn(body, key)).map((key) => [key, body[key]]))

function validateHousehold(body) {
  if (!body || typeof body.box_id !== 'string' || !body.box_id.trim() || body.box_id.length > 64) return 'box_id must be a non-empty string of at most 64 characters'
  for (const key of ['lat', 'lon']) if (body[key] != null && !Number.isFinite(Number(body[key]))) return `${key} must be numeric`
  if (body.lat != null && (body.lat < -90 || body.lat > 90)) return 'lat is out of range'
  if (body.lon != null && (body.lon < -180 || body.lon > 180)) return 'lon is out of range'
  if (body.backup_hours != null && (!Number.isFinite(Number(body.backup_hours)) || body.backup_hours < 0)) return 'backup_hours must be a non-negative number'
  if (typeof body.consent !== 'boolean') return 'consent is required'
  if (body.can_walk != null && typeof body.can_walk !== 'boolean') return 'can_walk must be a boolean'
  if (body.next_dialysis_due != null && !Number.isFinite(Date.parse(body.next_dialysis_due))) return 'next_dialysis_due must be a date'
  for (const field of ['address', 'floor', 'landmark', 'contact1_name', 'contact1_phone', 'contact2_name', 'contact2_phone', 'dependency']) {
    if (Object.hasOwn(body, field) && typeof body[field] !== 'string') return `${field} must be a string`
  }
  return null
}

function invalid(message) {
  return Object.assign(new Error(message), { status: 400 })
}

function validPassword(value) {
  return typeof value === 'string' && Buffer.byteLength(value) >= 12 && Buffer.byteLength(value) <= 72
}

function normalizeAlert(payload, routeOverride) {
  if (!payload || typeof payload.box !== 'string') throw invalid('box must be a string')
  const box = String(payload.box ?? '').trim(); const msg = Number(payload.msg)
  const event = codes[String(payload.event || '').toUpperCase()] || String(payload.event || '').toUpperCase()
  if (!box || box.length > 64 || !Number.isSafeInteger(msg) || msg < 0) throw Object.assign(new Error('box and non-negative integer msg are required'), { status: 400 })
  if (!events.has(event)) throw Object.assign(new Error('Unsupported event'), { status: 400 })
  if (payload.msg == null || typeof payload.msg === 'boolean' || String(payload.msg).trim() === '') throw invalid('msg is required')
  const number = (field, min, max, integer = false) => {
    const value = payload[field]
    if (value == null || value === '') return null
    const parsed = Number(value)
    if (typeof value === 'boolean' || !Number.isFinite(parsed) || parsed < min || parsed > max || (integer && !Number.isInteger(parsed))) {
      throw invalid(`Invalid ${field}`)
    }
    return parsed
  }
  const flag = (field) => {
    const value = payload[field]
    if (value == null || value === '') return null
    if (![true, false, 0, 1, '0', '1'].includes(value)) throw invalid(`Invalid ${field}`)
    return value === true || Number(value) === 1
  }
  const age = number('age_s', 0, 2147483647, true) ?? 0
  const timestamp = Date.now()
  const pressed = payload.pressed_at == null ? timestamp - age * 1000 : Date.parse(payload.pressed_at)
  if (!Number.isFinite(pressed)) throw invalid('Invalid pressed_at')
  const route = routeOverride || payload.route || 'wifi'
  if (!['wifi', 'lora', 'quick-form', 'sync'].includes(route)) throw invalid('Invalid route')
  return {
    box_id: box, msg_no: msg, event, age_s: age, pressed_at: new Date(pressed).toISOString(),
    received_at: new Date(timestamp).toISOString(), route,
    lat: number('lat', -90, 90), lon: number('lon', -180, 180),
    live: flag('live') ?? false, mains: flag('mains'),
    outage_s: number('outage_s', 0, 2147483647, true) ?? 0,
    box_batt: number('batt', 0, 100, true), remote_batt: number('rbatt', 0, 100, true),
    status: 'New', withdrawn: false, created_at: new Date(timestamp).toISOString(),
  }
}

// Give back the units held by an alert that is closed or withdrawn. Safe to call more than once:
// only assignments still marked 'Assigned' are released, and each is released exactly once.
async function releaseResources(trx, alertId, actor) {
  const released = await trx('assignments').where({ alert_id: alertId, status: 'Assigned' })
    .update({ status: 'Released', updated_at: now() }).returning('resource_id')
  for (const { resource_id: id } of released) {
    await trx('resources').where({ id }).increment('available', 1)
    await audit(actor, 'resource.release', `${id}<-${alertId}`, trx)
  }
}

async function storeAlert(trx, row) {
  const key = { box_id: row.box_id, msg_no: row.msg_no }
  const cancellable = ['VENTILATOR', 'DIALYSIS', 'OXYGEN', 'WHEELCHAIR', 'EVACUATE']
  const [alert] = await trx('alerts').insert(row).onConflict(['box_id', 'msg_no']).ignore().returning('*')
  if (!alert) return { alert: await trx('alerts').where(key).first(), created: false }

  if (row.event === 'CANCEL') {
    const request = await trx('alerts').where({ box_id: row.box_id, withdrawn: false })
      .whereIn('event', cancellable).whereNot({ status: 'Closed' })
      .where('msg_no', '<', row.msg_no).orderBy('msg_no', 'desc').first()
    if (request) {
      await trx('alerts').where({ id: request.id }).update({ withdrawn: true })
      await releaseResources(trx, request.id, row.box_id)
    }
  }
  return { alert, created: true }
}

function saveAlert(payload, routeOverride) {
  const row = normalizeAlert(payload, routeOverride)
  return db.transaction((trx) => storeAlert(trx, row))
}

function eventRank(alert, household, at, power) {
  const created = Date.parse(alert.pressed_at) || Date.parse(alert.created_at) || at
  if (alert.withdrawn || alert.status === 'Closed') return [9, 0, created, 'Withdrawn or closed', null]
  if (alert.event === 'CANCEL') return [8, 0, created, 'Request cancelled; retained in history', null]
  if (!household || !household.consent || !household.verified || !household.address || household.backup_hours == null) return [0, 0, created, 'Urgent: household details missing or unconfirmed', null]
  const elapsed = outageSeconds(alert, power, at)
  const spare = Number(household.backup_hours) * 3600 - elapsed - travelMinutes * 60
  if (alert.event === 'EVACUATE' || alert.event === 'VENTILATOR') return [0, spare, created, 'Now: evacuation or ventilator dependency', spare]
  if (alert.event === 'OXYGEN') { const level = spare <= 3600 ? 0 : 1; return [level, spare, created, level ? 'Soon: oxygen support needed' : 'Now: oxygen with ≤1 hour estimated spare', spare] }
  if (alert.event === 'DIALYSIS') {
    const due = household.next_dialysis_due ? new Date(household.next_dialysis_due).getTime() : NaN
    const seconds = Number.isFinite(due) ? Math.floor((due - at) / 1000) : 0
    return [seconds <= 0 ? 0 : 1, seconds, created, Number.isFinite(due) ? 'Dialysis session due' : 'Urgent: dialysis due time not recorded', spare]
  }
  if (alert.event === 'POWER_OFF' && power?.event === 'POWER_ON') return [2, spare, created, 'Power restored', spare]
  if (alert.event === 'POWER_OFF') return [spare <= 0 ? 0 : 1, spare, created, `Power outage: ${Math.floor(elapsed / 60)} min; backup is an estimate`, spare]
  if (alert.event === 'WHEELCHAIR') return [1, spare, created, 'Soon: mobility assistance requested', spare]
  return [2, spare, created, 'Check-in or power restored', spare]
}

function outageSeconds(alert, power, at) {
  if (power?.event === 'POWER_ON') return 0
  const marker = power || alert
  if (marker.event !== 'POWER_OFF' && marker.mains !== false && marker.mains !== 0) return Number(alert.outage_s) || 0
  const pressed = Date.parse(marker.pressed_at) || Date.parse(marker.received_at) || at
  return Math.max(0, Number(marker.outage_s) || 0) + Math.max(0, Math.floor((at - pressed) / 1000))
}

async function rankedFeed(user, activeOnly = false) {
  const feed = db('alerts')
  const homes = db('households')
  if (user.role === 'family') {
    feed.where({ box_id: user.box_id })
    homes.where({ box_id: user.box_id })
  }
  const [alerts, households] = await Promise.all([feed.orderBy('msg_no', 'desc'), homes])
  const byBox = new Map(households.map((h) => [h.box_id, h]))
  const power = new Map()
  for (const alert of alerts) {
    if (['POWER_OFF', 'POWER_ON'].includes(alert.event) && !power.has(alert.box_id)) power.set(alert.box_id, alert)
  }
  const at = Date.now()
  const ranked = alerts.filter((a) => !activeOnly || (a.status !== 'Closed' && !a.withdrawn && a.event !== 'CANCEL')).map((alert) => {
    const household = byBox.get(alert.box_id)
    const marker = power.get(alert.box_id)
    const rank = eventRank(alert, household, at, marker)
    if (rank[0] < 8 && overrideLevels.has(alert.priority_override)) {
      rank[0] = overrideLevels.get(alert.priority_override)
      rank[3] = `Responder override: ${alert.priority_override}. ${rank[3]}`
    }
    return { alert, household, rank, outage: outageSeconds(alert, marker, at) }
  })
  ranked.sort((a, b) => a.rank[0] - b.rank[0] || a.rank[1] - b.rank[1]
    || Number(Boolean(a.household?.can_walk)) - Number(Boolean(b.household?.can_walk))
    || a.rank[2] - b.rank[2] || Number(a.alert.id) - Number(b.alert.id))
  return Promise.all(ranked.map((entry, index) => serializeAlert(entry, index + 1)))
}

async function serializeAlert({ alert, household, rank: [, , , reason, spare], outage }, rank) {
  const assignments = await db('assignments').where({ alert_id: alert.id }).select('assignments.id', 'assignments.status', 'resources.type as resource').leftJoin('resources', 'resources.id', 'assignments.resource_id')
  return { id: alert.id, box_id: alert.box_id, msg_no: alert.msg_no, event: alert.event, pressed_at: alert.pressed_at, received_at: alert.received_at,
    route: alert.route, lat: alert.live && alert.lat != null ? alert.lat : (household?.consent ? household.lat : null) ?? alert.lat, lon: alert.live && alert.lon != null ? alert.lon : (household?.consent ? household.lon : null) ?? alert.lon,
    live: Boolean(alert.live), mains: alert.mains, outage_s: outage, box_batt: alert.box_batt, remote_batt: alert.remote_batt, status: alert.status,
    withdrawn: Boolean(alert.withdrawn), rank, priority_override: alert.priority_override ?? null, priority_reason: reason, time_to_spare_s: spare, estimated_backup: true, household: publicHousehold(household), assignments }
}

app.get('/health', async (_req, res, next) => {
  try { await db.raw('select 1'); res.json({ status: 'ok', service: 'vortex-lifeline-api', database: 'connected', timestamp: now() }) } catch (e) { next(e) }
})

app.post('/api/alerts', async (req, res, next) => {
  try {
    const box = typeof req.body?.box === 'string' ? req.body.box.trim() : ''
    const expected = Object.hasOwn(deviceTokens, box) ? deviceTokens[box] : null
    if (typeof expected !== 'string' || !expected || !safeEqual(expected, req.get('x-device-token') || '')) return res.status(401).json({ error: 'Unknown or invalid device token' })
    const result = await saveAlert(req.body)
    res.status(200).json({ saved: true, duplicate: !result.created, id: result.alert.id, box: result.alert.box_id, msg: result.alert.msg_no })
  } catch (e) { next(e) }
})

app.get('/api/alerts', signedIn, async (req, res, next) => {
  try {
    res.json(await rankedFeed(req.user))
  } catch (e) { next(e) }
})

app.patch('/api/alerts/:id/status', signedIn, responder, async (req, res, next) => {
  try {
    const { status, priority_override: priority } = req.body || {}
    const update = {}
    if (status !== undefined) {
      if (!statuses.has(status)) throw invalid('status must be New, Assigned, Reached, or Closed')
      update.status = status
    }
    if (priority !== undefined) {
      if (priority !== null && !overrideLevels.has(priority)) throw invalid('priority_override must be Now, Soon, Monitor, or null')
      update.priority_override = priority
    }
    if (!Object.keys(update).length) throw invalid('A status or priority_override is required')
    const alert = await db.transaction(async (trx) => {
      const [saved] = await trx('alerts').where({ id: req.params.id }).update(update).returning('*')
      if (saved && status !== undefined) await audit(req.user.username, 'alert.status', `${saved.id}:${status}`, trx)
      if (saved && status === 'Closed') await releaseResources(trx, saved.id, req.user.username)
      if (saved && priority !== undefined) await audit(req.user.username, 'alert.priority', `${saved.id}:${priority ?? 'automatic'}`, trx)
      return saved
    })
    if (!alert) return res.status(404).json({ error: 'Alert not found' })
    res.json({ id: alert.id, status: alert.status, priority_override: alert.priority_override })
  } catch (e) { next(e) }
})

app.get('/api/households', signedIn, async (req, res, next) => {
  try { const rows = req.user.role === 'family' ? await db('households').where({ box_id: req.user.box_id }) : await db('households').orderBy('box_id'); res.json(rows.map((h) => publicHousehold(h, req.user.role === 'family'))) } catch (e) { next(e) }
})
app.get('/api/households/:boxId', signedIn, async (req, res, next) => {
  try {
    if (!ownHousehold(req, req.params.boxId)) return res.status(403).json({ error: 'Families can access only their own household' })
    const h = await db('households').where({ box_id: req.params.boxId }).first()
    return h ? res.json(publicHousehold(h, req.user.role === 'family')) : res.status(404).json({ error: 'Household not found' })
  } catch (e) { next(e) }
})

app.post('/api/households', signedIn, responder, async (req, res, next) => {
  try {
    const problem = validateHousehold(req.body)
    if (problem) return res.status(400).json({ error: problem })
    if (!req.body.consent) return res.status(400).json({ error: 'Consent must be recorded before registration' })
    const boxId = req.body.box_id.trim()
    const existing = await db('households').where({ box_id: boxId }).first()
    if (req.body.password != null && !validPassword(req.body.password)) throw invalid('Password must be 12 to 72 UTF-8 bytes')
    const temporaryPassword = req.body.password || (existing ? null : crypto.randomBytes(12).toString('base64url'))
    const values = { ...pickHousehold(req.body), box_id: boxId, verified: true, updated_at: now() }
    if (temporaryPassword) { values.password_hash = await bcrypt.hash(temporaryPassword, 12); values.must_change_password = true }
    if (existing) await db('households').where({ box_id: boxId }).update(values)
    else await db('households').insert({ ...values, password_hash: values.password_hash || null, must_change_password: true, failed_logins: 0, locked_until: null })
    await audit(req.user.username, 'household.register', boxId)
    res.status(existing ? 200 : 201).json({ ...publicHousehold(await db('households').where({ box_id: boxId }).first()), ...(temporaryPassword ? { temporary_password: temporaryPassword } : {}) })
  } catch (e) { next(e) }
})

app.patch('/api/households/:boxId', signedIn, async (req, res, next) => {
  try {
    const boxId = req.params.boxId
    if (!ownHousehold(req, boxId)) return res.status(403).json({ error: 'Families can access only their own household' })
    const existing = await db('households').where({ box_id: boxId }).first()
    if (!existing) return res.status(404).json({ error: 'Household not found' })
    if (req.body.box_id && req.body.box_id !== boxId) return res.status(400).json({ error: 'box_id cannot be changed' })
    if ((req.body.password !== undefined || req.user.mustChangePassword) && !validPassword(req.body.password)) {
      throw invalid('Password must be 12 to 72 UTF-8 bytes')
    }
    const update = pickHousehold(req.body)
    const problem = validateHousehold({ ...publicHousehold(existing, true), ...update })
    if (problem) return res.status(400).json({ error: problem })
    if (req.body.password) { update.password_hash = await bcrypt.hash(req.body.password, 12); update.must_change_password = false }
    update.updated_at = now()
    await db('households').where({ box_id: boxId }).update(update); await audit(req.user.username, 'household.update', boxId)
    res.json(publicHousehold(await db('households').where({ box_id: boxId }).first(), req.user.role === 'family'))
  } catch (e) { next(e) }
})

app.get('/api/resources', signedIn, responder, async (_req, res, next) => {
  try { res.json(await db('resources').select('id', 'type', 'location', 'available').orderBy('type')) } catch (e) { next(e) }
})
app.post('/api/resources', signedIn, responder, async (req, res, next) => {
  try {
    const { type, location = '', available = 1 } = req.body || {}
    if (typeof type !== 'string' || !type.trim() || type.length > 80 || typeof location !== 'string' || location.length > 200
      || !Number.isInteger(available) || available < 0 || available > 2147483647) throw invalid('Invalid resource type, location, or availability')
    const row = { type: type.trim(), location, available }
    const [id] = await db('resources').insert(row).returning('id'); await audit(req.user.username, 'resource.create', row.type)
    res.status(201).json({ id: typeof id === 'object' ? id.id : id, ...row })
  } catch (e) { next(e) }
})
app.post('/api/assignments', signedIn, responder, async (req, res, next) => {
  try {
    const { alert_id, resource_id } = req.body || {}
    if (![alert_id, resource_id].every((id) => (typeof id === 'string' || typeof id === 'number') && /^\d+$/.test(String(id)) && Number.isSafeInteger(Number(id)) && Number(id) > 0)) {
      throw invalid('Valid alert_id and resource_id are required')
    }
    const result = await db.transaction(async (trx) => {
      const alert = await trx('alerts').where({ id: alert_id }).forUpdate().first()
      if (!alert) return { status: 404, body: { error: 'Alert not found' } }
      if (alert.withdrawn || alert.event === 'CANCEL' || !['New', 'Assigned'].includes(alert.status)) {
        return { status: 409, body: { error: 'Alert cannot receive an assignment' } }
      }
      const key = { alert_id: alert.id, resource_id }
      const existing = await trx('assignments').where({ ...key, status: 'Assigned' }).first()
      if (existing) return { status: 200, body: existing }
      const updated = await trx('resources').where({ id: key.resource_id }).where('available', '>', 0).decrement('available', 1)
      if (!updated) return { status: 409, body: { error: 'Resource is not available' } }
      const timestamp = now()
      const [assignment] = await trx('assignments').insert({ ...key, status: 'Assigned', created_at: timestamp, updated_at: timestamp }).returning('*')
      await trx('alerts').where({ id: alert.id }).update({ status: 'Assigned' })
      await audit(req.user.username, 'resource.assign', `${key.resource_id}->${alert.id}`, trx)
      return { status: 201, body: assignment }
    })
    res.status(result.status).json(result.body)
  } catch (e) { next(e) }
})

app.post('/api/login', loginLimiter, async (req, res, next) => {
  try {
    const family = Boolean(req.body.box_id); const identifier = req.body.box_id || req.body.username
    if (typeof identifier !== 'string' || !identifier || typeof req.body.password !== 'string' || !req.body.password) return res.status(400).json({ error: 'username or box_id and password are required' })
    const record = family ? await db('households').where({ box_id: identifier }).first() : await db('users').where({ username: identifier }).first()
    if (!record) return res.status(401).json({ error: 'Invalid credentials' })
    if (record.locked_until && new Date(record.locked_until) > new Date()) return res.status(423).json({ error: 'Account temporarily locked' })
    if (!record.password_hash || !(await bcrypt.compare(req.body.password, record.password_hash))) {
      const failures = Number(record.failed_logins || 0) + 1; const table = family ? 'households' : 'users'
      await db(table).where(family ? { box_id: identifier } : { username: identifier }).update({ failed_logins: failures >= 5 ? 0 : failures, locked_until: failures >= 5 ? new Date(Date.now() + 15 * 60_000).toISOString() : null })
      return res.status(401).json({ error: 'Invalid credentials' })
    }
    const table = family ? 'households' : 'users'; const key = family ? { box_id: identifier } : { username: identifier }
    await db(table).where(key).update({ failed_logins: 0, locked_until: null })
    if (!family && !record.active) return res.status(401).json({ error: 'Account is inactive' })
    const claims = family ? { kind: 'family', box_id: record.box_id, sub: record.box_id } : { kind: 'admin', sub: String(record.id), role: record.role }
    const access_token = jwt.sign(claims, secret, { expiresIn: '12h' })
    res.json({ access_token, token_type: 'bearer', role: family ? 'family' : record.role, box_id: family ? record.box_id : null, must_change_password: family && Boolean(record.must_change_password) })
  } catch (e) { next(e) }
})

app.post('/api/admin/users', signedIn, async (req, res, next) => {
  try {
    if (req.user.role !== 'super_admin') return res.status(403).json({ error: 'Only a super admin can issue accounts' })
    if (!req.body.username || !validPassword(req.body.password) || !['admin', 'responder'].includes(req.body.role || 'responder')) return res.status(400).json({ error: 'username, 12+ character password, and valid role required' })
    const [id] = await db('users').insert({ username: req.body.username, role: req.body.role || 'responder', password_hash: await bcrypt.hash(req.body.password, 12), active: true, failed_logins: 0 }).returning('id')
    await audit(req.user.username, 'user.create', req.body.username); res.status(201).json({ id: typeof id === 'object' ? id.id : id, username: req.body.username, role: req.body.role || 'responder', active: true })
  } catch (e) { next(e) }
})
app.get('/api/admin/users', signedIn, async (req, res, next) => {
  try {
    if (req.user.role !== 'super_admin') return res.status(403).json({ error: 'Only a super admin can view accounts' })
    const rows = await db('users').select('id', 'username', 'role', 'active', 'locked_until').orderBy('id')
    res.json(rows.map((u) => ({ ...u, active: Boolean(u.active) })))
  } catch (e) { next(e) }
})
app.get('/api/admin/audit', signedIn, async (req, res, next) => {
  try {
    if (req.user.role !== 'super_admin') return res.status(403).json({ error: 'Only a super admin can view the audit log' })
    const limit = Math.min(Math.max(Math.trunc(Number(req.query.limit)) || 200, 1), 1000)
    res.json(await db('audit_log').select('id', 'actor', 'action', 'target', 'time').orderBy('id', 'desc').limit(limit))
  } catch (e) { next(e) }
})
app.patch('/api/admin/users/:username', signedIn, async (req, res, next) => {
  try {
    if (req.user.role !== 'super_admin') return res.status(403).json({ error: 'Only a super admin can manage accounts' })
    const { role, password, unlock } = req.body || {}
    const update = {}; const changes = []
    if (role !== undefined) {
      if (!['admin', 'responder'].includes(role)) throw invalid('role must be admin or responder')
      update.role = role; changes.push(`role=${role}`)
    }
    if (password !== undefined) {
      if (!validPassword(password)) throw invalid('Password must be 12 to 72 UTF-8 bytes')
      update.password_hash = await bcrypt.hash(password, 12); changes.push('password-reset')
    }
    if (unlock === true || password !== undefined) { update.failed_logins = 0; update.locked_until = null }
    if (unlock === true) changes.push('unlock')
    if (!changes.length) throw invalid('A role, password, or unlock is required')
    const username = req.params.username
    const target = await db('users').where({ username }).first()
    if (!target) return res.status(404).json({ error: 'Account not found' })
    if (role !== undefined && target.role === 'super_admin') return res.status(403).json({ error: 'A super admin role cannot be changed' })
    await db.transaction(async (trx) => {
      await trx('users').where({ id: target.id }).update(update)
      await audit(req.user.username, 'user.update', `${username}:${changes.join(',')}`, trx)
    })
    res.json({ username, role: update.role ?? target.role, active: Boolean(target.active) })
  } catch (e) { next(e) }
})
app.patch('/api/admin/users/:username/active', signedIn, async (req, res, next) => {
  try {
    if (req.user.role !== 'super_admin') return res.status(403).json({ error: 'Only a super admin can manage accounts' })
    if (typeof req.body?.active !== 'boolean') throw invalid('active must be a boolean')
    const active = req.body.active; const count = await db('users').where({ username: req.params.username }).update({ active })
    if (!count) return res.status(404).json({ error: 'Account not found' })
    await audit(req.user.username, 'user.active', `${req.params.username}:${active}`); res.json({ username: req.params.username, active })
  } catch (e) { next(e) }
})

app.post('/api/quick-help', async (req, res, next) => {
  try {
    const row = normalizeAlert(req.body, 'quick-form')
    if (!['VENTILATOR', 'DIALYSIS', 'OXYGEN', 'WHEELCHAIR', 'EVACUATE'].includes(row.event)) {
      throw invalid('Quick help requires an assistance event')
    }
    const result = await db.transaction(async (trx) => {
      await trx('households').insert({
        box_id: row.box_id, verified: false, consent: false, updated_at: now(),
      }).onConflict('box_id').ignore()
      const household = await trx('households').where({ box_id: row.box_id }).first()
      if (household.verified) throw Object.assign(new Error('Quick help is for unregistered households'), { status: 409 })
      return storeAlert(trx, row)
    })
    res.status(result.created ? 201 : 200).json({ id: result.alert.id, unverified: true, saved: true })
  } catch (e) { next(e) }
})

function parseLoRa(line) {
  const p = String(line).trim().split('|')
  if (p[0] !== 'BOX' || p.length !== 11) throw invalid('Expected BOX|id|msg|event|age|mains|outage|lat|lon|live|batt')
  return { box: p[1], msg: p[2], event: p[3], age_s: p[4], mains: p[5], outage_s: p[6], lat: p[7], lon: p[8], live: p[9], batt: p[10], route: 'lora' }
}
app.post('/api/receiver/packet', signedIn, responder, async (req, res, next) => {
  try { const result = await saveAlert(parseLoRa(req.body.line), 'lora'); res.json({ saved: true, duplicate: !result.created, id: result.alert.id }) } catch (e) { next(e) }
})

function authorizeSync(req, res, next) {
  const configured = process.env.SYNC_TOKEN
  if (configured && safeEqual(configured, req.get('x-sync-token') || '')) return next()
  auth(req, res, () => loadUser(req, res, () => responder(req, res, next)))
}

function syncTimestamp(value, field) {
  if (typeof value !== 'string' || !Number.isFinite(Date.parse(value))) throw invalid(`Invalid ${field}`)
  return new Date(value).toISOString()
}

app.all('/api/sync', authorizeSync, async (req, res, next) => {
  try {
    if (!['GET', 'POST'].includes(req.method)) return res.set('Allow', 'GET, POST').sendStatus(405)
    if (req.method === 'POST') {
      const { alerts = [], households = [], complete = false } = req.body || {}
      if (!Array.isArray(alerts) || !Array.isArray(households)) throw invalid('alerts and households must be arrays')
      const incomingAlerts = alerts.map((item) => {
        const row = normalizeAlert({
          ...item, box: item.box ?? item.box_id, msg: item.msg ?? item.msg_no,
          batt: item.batt ?? item.box_batt, rbatt: item.rbatt ?? item.remote_batt,
        })
        if (item.received_at != null) row.received_at = syncTimestamp(item.received_at, 'received_at')
        row.withdrawn = item.withdrawn === true || item.withdrawn === 1
        return row
      }).sort((a, b) => a.box_id.localeCompare(b.box_id) || a.msg_no - b.msg_no)
      const incomingHomes = households.map((item) => {
        const problem = validateHousehold(item)
        if (problem) throw invalid(problem)
        return { ...pickHousehold(item), box_id: item.box_id.trim(), verified: item.verified === true,
          updated_at: syncTimestamp(item.updated_at, 'updated_at') }
      })
      await db.transaction(async (trx) => {
        for (const row of incomingHomes) {
          await trx('households').insert(row).onConflict('box_id').merge()
            .where('households.updated_at', '<', row.updated_at)
        }
        for (const row of incomingAlerts) {
          const result = await storeAlert(trx, row)
          if (row.withdrawn && !result.alert.withdrawn) {
            await trx('alerts').where({ id: result.alert.id }).update({ withdrawn: true })
            await releaseResources(trx, result.alert.id, 'sync')
          }
        }
        if (complete === true) await audit(req.user?.username || 'sync-worker', 'sync.complete', 'laptop-cloud', trx)
      })
      return res.json({ saved: true })
    }

    const since = req.query.since == null ? '1970-01-01T00:00:00.000Z' : syncTimestamp(req.query.since, 'since')
    const cursor = now()
    const [households, alerts] = await Promise.all([
      db('households').whereBetween('updated_at', [since, cursor]),
      db('alerts').whereBetween('created_at', [since, cursor]).orderBy('msg_no'),
    ])
    res.json({ households: households.map((h) => publicHousehold(h)), alerts, cursor })
  } catch (e) { next(e) }
})

// ---- Public map data for the phone app (no personal data) ---------------------------------------
const placeTypes = new Set(['HOSPITAL', 'MEDICAL', 'FIRE', 'NGO', 'SHOP'])
const hazardKinds = new Set(['FLOOD', 'FIRE', 'CYCLONE', 'ROAD_BLOCKED', 'POWER_OUTAGE', 'OTHER'])

function coords(body) {
  const lat = body?.lat == null ? NaN : Number(body.lat)
  const lon = body?.lon == null ? NaN : Number(body.lon)
  if (!Number.isFinite(lat) || lat < -90 || lat > 90 || !Number.isFinite(lon) || lon < -180 || lon > 180) throw invalid('lat and lon are required and must be valid coordinates')
  return { lat, lon }
}

function placeFrom(body) {
  const name = String(body?.name ?? '').trim()
  const type = String(body?.type ?? '').toUpperCase()
  if (!name || name.length > 200) throw invalid('name is required (at most 200 characters)')
  if (!placeTypes.has(type)) throw invalid('type must be HOSPITAL, MEDICAL, FIRE, NGO, or SHOP')
  return { name, type, ...coords(body), phone: String(body?.phone ?? '').trim().slice(0, 60), updated_at: now() }
}

function hazardFrom(body) {
  const kind = String(body?.kind ?? '').toUpperCase()
  const title = String(body?.title ?? '').trim()
  const radius = body?.radius_m == null ? NaN : Number(body.radius_m)
  if (!hazardKinds.has(kind)) throw invalid(`kind must be one of ${[...hazardKinds].join(', ')}`)
  if (!title || title.length > 200) throw invalid('title is required (at most 200 characters)')
  if (!Number.isInteger(radius) || radius < 50 || radius > 100000) throw invalid('radius_m must be a whole number from 50 to 100000')
  const note = String(body?.note ?? '').slice(0, 500)
  return { kind, title, note, ...coords(body), radius_m: radius, active: body?.active !== false, updated_at: now() }
}

app.get('/api/places', async (req, res, next) => {
  try {
    let query = db('places').select('id', 'name', 'type', 'lat', 'lon', 'phone')
    if (req.query.bbox != null) {
      const b = String(req.query.bbox).split(',').map(Number)
      if (b.length !== 4 || b.some((n) => !Number.isFinite(n))) throw invalid('bbox must be south,west,north,east')
      query = query.whereBetween('lat', [b[0], b[2]]).whereBetween('lon', [b[1], b[3]])
    }
    res.set('Cache-Control', 'public, max-age=300')
    res.json(await query.orderBy('id').limit(20000))
  } catch (e) { next(e) }
})

app.post('/api/places', signedIn, responder, async (req, res, next) => {
  try {
    const row = placeFrom(req.body)
    const [id] = await db('places').insert(row).returning('id').then((r) => r.map((x) => x.id ?? x))
    await audit(req.user.username, 'place.create', id)
    res.status(201).json({ id, ...row })
  } catch (e) { next(e) }
})

app.get('/api/hazards', async (_req, res, next) => {
  try {
    res.set('Cache-Control', 'public, max-age=60')
    res.json(await db('hazards').where({ active: true }).select('id', 'kind', 'title', 'note', 'lat', 'lon', 'radius_m', 'updated_at').orderBy('id', 'desc').limit(500))
  } catch (e) { next(e) }
})

app.post('/api/hazards', signedIn, responder, async (req, res, next) => {
  try {
    const row = hazardFrom(req.body)
    const [id] = await db('hazards').insert(row).returning('id').then((r) => r.map((x) => x.id ?? x))
    await audit(req.user.username, 'hazard.create', id)
    res.status(201).json({ id, ...row })
  } catch (e) { next(e) }
})

app.patch('/api/hazards/:id', signedIn, responder, async (req, res, next) => {
  try {
    const existing = await db('hazards').where({ id: req.params.id }).first()
    if (!existing) return res.status(404).json({ error: 'Hazard not found' })
    const row = hazardFrom({ ...existing, ...req.body })
    await db('hazards').where({ id: existing.id }).update(row)
    await audit(req.user.username, 'hazard.update', existing.id)
    res.json({ id: existing.id, ...row })
  } catch (e) { next(e) }
})

app.get('/api/status', signedIn, async (req, res, next) => {
  try {
    const lastSync = await db('audit_log').where({ action: 'sync.complete' }).orderBy('id', 'desc').first()
    res.json({ last_synced: lastSync?.time ?? null, alerts: await rankedFeed(req.user, true) })
  } catch (e) { next(e) }
})

app.get('/', (_req, res) => res.sendFile(path.join(here, 'static', 'index.html')))
app.use('/api', (_req, res) => res.status(404).json({ error: 'API route not found' }))
app.use((error, _req, res, _next) => {
  console.error('Backend error:', error)
  res.status(error.status || 500).json({ error: error.status ? error.message : 'Internal server error' })
})

// Repairs units left held by alerts that were closed or withdrawn before releasing existed.
function releaseStaleAssignments() {
  return db.transaction(async (trx) => {
    const stale = await trx('assignments').join('alerts', 'alerts.id', 'assignments.alert_id')
      .where('assignments.status', 'Assigned')
      .where((q) => q.where('alerts.status', 'Closed').orWhere('alerts.withdrawn', true))
      .distinct('assignments.alert_id')
    for (const { alert_id: id } of stale) await releaseResources(trx, id, 'startup')
  })
}

async function start() {
  if (process.env.NODE_ENV === 'production' && (!process.env.JWT_SECRET || !process.env.DEVICE_TOKENS)) throw new Error('JWT_SECRET and DEVICE_TOKENS are required in production')
  await ensureSchema()
  await releaseStaleAssignments()
  await seedSuperAdmin()
  app.listen(port, '0.0.0.0', () => console.log(`Vortex LifeLine API listening on http://0.0.0.0:${port}`))
}
start().catch((error) => { console.error('Failed to start Vortex backend:', error); process.exit(1) })

async function shutdown() { await db.destroy(); process.exit(0) }
process.on('SIGINT', shutdown)
process.on('SIGTERM', shutdown)
