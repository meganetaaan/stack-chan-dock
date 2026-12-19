import { createHash, randomUUID } from 'node:crypto'
import { fork, type ChildProcess } from 'node:child_process'
import { existsSync, mkdirSync, readFileSync, renameSync, unlinkSync, writeFileSync } from 'node:fs'
import { createServer } from 'node:http'
import { join } from 'node:path'
import { privateAddress } from './provider.js'
import { pairingPage } from './pair-page.js'

const [origin, gemma, ip, dir, portArg] = process.argv.slice(2)
const port = Number(portArg)
if (!origin || new URL(origin).origin !== origin || !origin.startsWith('https://') ||
    !gemma || !ip || !privateAddress(ip) || !dir || !Number.isInteger(port) || port < 1 || port > 65535 ||
    process.env.NODE_TLS_REJECT_UNAUTHORIZED === '0') throw Error('Expected HTTPS origin, Gemma file, LAN IP, private directory and port')
mkdirSync(dir, { recursive: true, mode: 0o700 })
const file = join(dir, createHash('sha256').update(origin).digest('hex') + '.credential')
const host = '127.0.0.1:' + port
const auth = randomUUID()
let credential = existsSync(file) ? readFileSync(file, 'utf8').trim() : ''
let phase = credential ? 'connecting' : 'new'
let name = ''
let child: ChildProcess | undefined
let assigned: string | undefined
let busy = false

function stop() {
  child?.kill()
  child = undefined
  assigned = undefined
}

function start(deviceId: string) {
  if (assigned === deviceId) return
  stop()
  phase = 'connecting'
  assigned = deviceId
  const worker = fork(new URL('./hub-ptt.js', import.meta.url), [origin!, deviceId, file, gemma!, ip!])
  child = worker
  worker.on('message', event => {
    if (child !== worker) return
    if (event === 'Hub registered webrtc.ptt.v1' || event === 'Hub session ended' ||
        event === 'peer closed' || event === 'peer failed') phase = 'online'
    if (event === 'PTT ready') phase = 'ready'
    if (event === 'Hub disconnected') phase = 'connecting'
  })
  function ended() {
    if (child !== worker) return
    child = undefined
    assigned = undefined
    phase = 'connecting'
  }
  worker.on('exit', ended)
  worker.on('error', ended)
}

async function hub(path: string, options: RequestInit) {
  return fetch(origin + '/provider/v1/' + path, {
    method: 'POST', redirect: 'error', signal: AbortSignal.timeout(7000), ...options,
  })
}

async function poll() {
  if (!credential || busy) return
  const token = credential
  busy = true
  try {
    const response = await hub('assignment', { headers: { Authorization: 'Bearer ' + token } })
    if (credential !== token) return
    if (response.status === 401) {
      stop()
      phase = 'revoked'
      credential = ''
      unlinkSync(file)
      return
    }
    if (!response.ok) throw Error()
    const data = await response.json()
    if (credential !== token) return
    if (typeof data.name !== 'string') throw Error()
    name = data.name
    if (data.deviceId === null) {
      stop()
      phase = 'waiting'
    } else if (typeof data.deviceId === 'string' && data.deviceId) {
      start(data.deviceId)
    } else throw Error()
  } catch {
    if (token === credential) {
      stop()
      phase = 'retrying'
    }
  } finally {
    busy = false
  }
}

let pairing = false
const server = createServer({ maxHeaderSize: 8192, requestTimeout: 10000 }, async (req, res) => {
  res.setHeader('Cache-Control', 'no-store')
  res.setHeader('X-Content-Type-Options', 'nosniff')
  res.setHeader('Content-Security-Policy', "default-src 'none'; style-src 'unsafe-inline'; script-src 'nonce-" + auth + "'; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'")
  const send = (status: number, data: object = {}) => {
    res.writeHead(status, { 'Content-Type': 'application/json' }).end(JSON.stringify(data))
  }
  if (req.headers.host !== host || (req.headers.origin && req.headers.origin !== 'http://' + host)) return send(403)
  if (req.method === 'GET' && req.url === '/') {
    res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' }).end(pairingPage(auth))
    return
  }
  if (req.headers['x-dock'] !== auth) return send(403)
  if (req.method === 'GET' && req.url === '/status') return send(200, { phase, name, origin })
  if (req.method !== 'POST' || req.url !== '/pair' || req.headers.origin !== 'http://' + host) return send(403)
  if (pairing) return send(409)
  pairing = true
  try {
    if (!(Number(req.headers['content-length']) <= 128)) return send(400)
    let raw = ''
    for await (const chunk of req) raw += chunk
    const hex = raw.replace(/[\s-]/g, '').toUpperCase()
    if (!/^[A-F0-9]{12}$/.test(hex)) return send(400)
    const code = hex.match(/.{4}/g)!.join('-')
    const response = await hub('pair', { headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ code }) })
    if (!response.ok) return send(response.status === 429 ? 429 : response.status < 500 ? 400 : 502)
    const data = await response.json()
    if (typeof data.credential !== 'string' || !data.credential || typeof data.name !== 'string') return send(502)
    const temp = file + '.' + randomUUID()
    try {
      writeFileSync(temp, data.credential, { mode: 0o600, flag: 'wx' })
      renameSync(temp, file)
    } catch {
      if (existsSync(temp)) unlinkSync(temp)
      return send(507)
    }
    stop()
    credential = data.credential
    name = data.name
    phase = 'connecting'
    send(200)
    void poll()
  } catch {
    send(502)
  } finally {
    pairing = false
  }
})
process.once('exit', stop)
server.listen(port, '127.0.0.1', () => {
  console.log('PC Dock http://' + host)
  setInterval(poll, 3000)
  void poll()
})
