import 'dotenv/config'
import knexFactory from 'knex'
import path from 'node:path'

const url = process.env.DATABASE_URL || 'sqlite://./lifeline.db'
const isSqlite = url.startsWith('sqlite:')
const filename = url.replace(/^sqlite:\/\//, '')
export const db = knexFactory(isSqlite
  ? { client: 'better-sqlite3', connection: { filename: path.resolve(filename || './lifeline.db') }, useNullAsDefault: true }
  : { client: 'pg', connection: { connectionString: url }, pool: { min: 0, max: 5 } })
export const isSqliteDatabase = isSqlite

export async function ensureSchema() {
  if (!(await db.schema.hasTable('households'))) await db.schema.createTable('households', (t) => {
    t.string('box_id', 64).primary(); t.text('address').notNullable().defaultTo(''); t.string('floor', 100).notNullable().defaultTo(''); t.string('landmark', 200).notNullable().defaultTo('')
    t.float('lat').nullable(); t.float('lon').nullable(); t.string('contact1_name', 120).notNullable().defaultTo(''); t.string('contact1_phone', 40).notNullable().defaultTo('')
    t.string('contact2_name', 120).notNullable().defaultTo(''); t.string('contact2_phone', 40).notNullable().defaultTo(''); t.string('dependency', 40).notNullable().defaultTo('UNKNOWN')
    t.boolean('can_walk').notNullable().defaultTo(false); t.float('backup_hours').nullable(); t.string('next_dialysis_due').nullable(); t.boolean('consent').notNullable().defaultTo(false)
    t.boolean('verified').notNullable().defaultTo(true); t.string('updated_at').notNullable(); t.string('password_hash').nullable(); t.boolean('must_change_password').notNullable().defaultTo(true)
    t.integer('failed_logins').notNullable().defaultTo(0); t.string('locked_until').nullable()
  })
  if (!(await db.schema.hasTable('alerts'))) await db.schema.createTable('alerts', (t) => {
    t.increments('id').primary(); t.string('box_id', 64).notNullable().index(); t.bigInteger('msg_no').notNullable(); t.string('event', 32).notNullable()
    t.string('pressed_at').notNullable(); t.string('received_at').notNullable(); t.string('route', 16).notNullable().defaultTo('wifi'); t.float('lat').nullable(); t.float('lon').nullable()
    t.boolean('live').notNullable().defaultTo(false); t.boolean('mains').nullable(); t.integer('outage_s').notNullable().defaultTo(0); t.integer('box_batt').nullable()
    t.integer('remote_batt').nullable(); t.integer('age_s').notNullable().defaultTo(0); t.string('status', 16).notNullable().defaultTo('New').index()
    t.boolean('withdrawn').notNullable().defaultTo(false); t.string('created_at').notNullable(); t.unique(['box_id', 'msg_no'])
  })
  if (!(await db.schema.hasColumn('alerts', 'priority_override'))) await db.schema.alterTable('alerts', (t) => {
    t.string('priority_override', 8).nullable()
  })
  if (!(await db.schema.hasTable('resources'))) await db.schema.createTable('resources', (t) => {
    t.increments('id').primary(); t.string('type', 80).notNullable(); t.string('location', 200).notNullable().defaultTo(''); t.integer('available').notNullable().defaultTo(1)
  })
  if (!(await db.schema.hasTable('assignments'))) await db.schema.createTable('assignments', (t) => {
    t.increments('id').primary(); t.integer('alert_id').notNullable().references('id').inTable('alerts'); t.integer('resource_id').notNullable().references('id').inTable('resources')
    t.string('status', 24).notNullable().defaultTo('Assigned'); t.string('created_at').notNullable(); t.string('updated_at').notNullable()
  })
  if (!(await db.schema.hasTable('users'))) await db.schema.createTable('users', (t) => {
    t.increments('id').primary(); t.string('username', 100).notNullable().unique(); t.string('role', 24).notNullable().defaultTo('responder'); t.string('password_hash').notNullable()
    t.boolean('active').notNullable().defaultTo(true); t.integer('failed_logins').notNullable().defaultTo(0); t.string('locked_until').nullable()
  })
  if (!(await db.schema.hasTable('audit_log'))) await db.schema.createTable('audit_log', (t) => {
    t.increments('id').primary(); t.string('actor', 100).notNullable(); t.string('action', 100).notNullable(); t.string('target', 200).notNullable(); t.string('time').notNullable()
  })
  // Public map data for the phone app: help locations (OpenStreetMap import or manual) and hazard zones.
  if (!(await db.schema.hasTable('places'))) await db.schema.createTable('places', (t) => {
    t.increments('id').primary(); t.string('osm_id', 40).nullable().unique(); t.string('name', 200).notNullable(); t.string('type', 16).notNullable().index()
    t.float('lat').notNullable(); t.float('lon').notNullable(); t.string('phone', 60).notNullable().defaultTo(''); t.string('updated_at').notNullable()
  })
  if (!(await db.schema.hasTable('hazards'))) await db.schema.createTable('hazards', (t) => {
    t.increments('id').primary(); t.string('kind', 24).notNullable(); t.string('title', 200).notNullable(); t.text('note').notNullable().defaultTo('')
    t.float('lat').notNullable(); t.float('lon').notNullable(); t.integer('radius_m').notNullable(); t.boolean('active').notNullable().defaultTo(true)
    t.string('updated_at').notNullable()
  })
}
