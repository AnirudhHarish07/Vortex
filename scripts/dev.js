import { spawn } from 'node:child_process'

const services = [
  { name: 'frontend', cwd: new URL('../frontend/', import.meta.url), args: ['node_modules/vite/bin/vite.js'] },
  { name: 'backend', cwd: new URL('../backend/', import.meta.url), args: ['--watch', 'src/api-server.js'] },
]
const children = []
let stopping = false

function stop(code = 0) {
  if (stopping) return
  stopping = true
  for (const child of children) {
    if (child.exitCode == null && !child.killed) child.kill('SIGTERM')
  }
  setTimeout(() => process.exit(code), 500)
}

for (const service of services) {
  const child = spawn(process.execPath, service.args, {
    cwd: service.cwd,
    stdio: 'inherit',
  })
  children.push(child)
  child.on('error', (error) => {
    console.error(`[${service.name}] ${error.message}`)
    stop(1)
  })
  child.on('exit', (code) => {
    if (!stopping && code !== 0) {
      console.error(`[${service.name}] exited with code ${code}`)
      stop(code || 1)
    }
  })
}

process.on('SIGINT', () => stop(0))
process.on('SIGTERM', () => stop(0))
