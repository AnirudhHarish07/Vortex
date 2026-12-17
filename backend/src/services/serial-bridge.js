// Read BOX packets from the responder laptop's USB LoRa receiver.
import 'dotenv/config'
import { SerialPort } from 'serialport'
import { ReadlineParser } from '@serialport/parser-readline'
import axios from 'axios'

const serialPath = process.env.SERIAL_PATH || 'COM5'
const baudRate = Number(process.env.SERIAL_BAUD) || 115200
const target = process.env.BRIDGE_TARGET || 'http://127.0.0.1:4000/api/receiver/packet'
const token = process.env.BRIDGE_ADMIN_TOKEN || ''
let port
let reconnectTimer

function connect() {
  port = new SerialPort({ path: serialPath, baudRate, autoOpen: false })
  const parser = port.pipe(new ReadlineParser({ delimiter: '\n' }))
  parser.on('data', async (raw) => {
    const line = String(raw).trim()
    if (!line.startsWith('BOX|')) return
    try {
      const { data } = await axios.post(target, { line }, { headers: { Authorization: `Bearer ${token}` }, timeout: 8000 })
      console.log('LoRa packet stored:', data)
    } catch (error) { console.error('Could not forward LoRa packet:', error.response?.data || error.message) }
  })
  port.on('error', (error) => console.error('Serial receiver error:', error.message))
  port.on('close', () => {
    console.error('Serial receiver disconnected; retrying in 5 seconds')
    clearTimeout(reconnectTimer); reconnectTimer = setTimeout(connect, 5000)
  })
  port.open((error) => { if (error) console.error(`Cannot open ${serialPath}:`, error.message); else console.log(`Listening on ${serialPath} at ${baudRate} baud`) })
}

connect()
