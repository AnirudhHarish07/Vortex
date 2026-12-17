// Bidirectional cloud/laptop synchronization; duplicate alerts remain idempotent.
import 'dotenv/config'
import axios from 'axios'
import { readFile, rename, writeFile } from 'node:fs/promises'

const cloud = (process.env.CLOUD_API_URL || '').replace(/\/$/, '')
const local = (process.env.LOCAL_API_URL || 'http://127.0.0.1:4000').replace(/\/$/, '')
const token = process.env.SYNC_TOKEN || ''
const cursorFile = process.env.SYNC_CURSOR_FILE || './.sync-cursor'
const wait = (ms) => new Promise((resolve) => setTimeout(resolve, ms))

if (!cloud || !token) throw new Error('Set CLOUD_API_URL and SYNC_TOKEN to run the sync worker')
let cursors = { cloud: '', local: '' }
try {
  const saved = JSON.parse(await readFile(cursorFile, 'utf8'))
  if (saved && typeof saved === 'object') cursors = saved
} catch (error) {
  if (error.code !== 'ENOENT' && !(error instanceof SyntaxError)) throw error
  // An old shared cursor cannot safely resume the two independent streams.
}

const overlapMs = 5 * 60_000
const maxBatchBytes = 30 * 1024
const options = { headers: { 'x-sync-token': token, Authorization: `Bearer ${token}` }, timeout: 20000 }

async function pull(origin, since) {
  const cursor = Date.parse(since)
  const params = Number.isFinite(cursor) ? { since: new Date(Math.max(0, cursor - overlapMs)).toISOString() } : undefined
  const { data } = await axios.get(`${origin}/api/sync`, { ...options, params })
  return data
}

async function upload(origin, { alerts, households }) {
  for (const [key, items] of Object.entries({ households, alerts })) {
    let batch = []
    let size = 16
    for (const item of items) {
      const bytes = Buffer.byteLength(JSON.stringify(item)) + 1
      if (batch.length && size + bytes > maxBatchBytes) {
        await axios.post(`${origin}/api/sync`, { [key]: batch }, options)
        batch = []
        size = 16
      }
      batch.push(item)
      size += bytes
    }
    if (batch.length) await axios.post(`${origin}/api/sync`, { [key]: batch }, options)
  }
}

while (true) {
  try {
    const [fromCloud, fromLaptop] = await Promise.all([pull(cloud, cursors.cloud), pull(local, cursors.local)])
    await upload(local, fromCloud)
    await upload(cloud, fromLaptop)
    await axios.post(`${local}/api/sync`, { complete: true }, options)
    const next = { cloud: fromCloud.cursor, local: fromLaptop.cursor }
    await writeFile(`${cursorFile}.tmp`, JSON.stringify(next), 'utf8')
    await rename(`${cursorFile}.tmp`, cursorFile)
    cursors = next
    console.log('Cloud and laptop sync complete')
  } catch (error) { console.error('Sync paused; retrying:', error.response?.status || error.message) }
  await wait(60_000)
}
