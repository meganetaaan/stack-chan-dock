import { randomUUID } from 'node:crypto'
import { createServer, type ServerResponse } from 'node:http'
import { isIPv4 } from 'node:net'
import { WebSocketServer, WebSocket } from 'ws'

export function createLanHub(deviceId: string, deviceToken: string, dockToken: string) {
  if (!deviceId || deviceToken.length < 24 || dockToken.length < 24 || deviceToken === dockToken) {
    throw new Error('Use distinct device and Dock credentials')
  }
  const registrations = new WebSocketServer({ noServer: true, maxPayload: 128 * 1024 })
  let dock: WebSocket | undefined
  let pending: { id: string, response: ServerResponse, timer: NodeJS.Timeout } | undefined

  function reply(code: number, text = '') {
    if (!pending) return
    const { timer, response } = pending
    pending = undefined
    clearTimeout(timer)
    response.writeHead(code, {
      'Content-Type': code === 200 ? 'application/sdp' : 'text/plain',
      'Content-Length': Buffer.byteLength(text),
      'Cache-Control': 'no-store', Connection: 'close',
    }).end(text)
  }

  const control = createServer((_, res) => res.writeHead(404).end())
  control.on('upgrade', (request, socket, head) => {
    if (request.url !== '/dock' || request.headers.authorization !== 'Bearer ' + dockToken) {
      socket.destroy()
      return
    }
    registrations.handleUpgrade(request, socket, head, client => {
      const deadline = setTimeout(() => client.terminate(), 5000)
      client.on('error', () => client.terminate())
      client.on('close', () => {
        clearTimeout(deadline)
        if (dock === client) {
          dock = undefined
          reply(503)
        }
      })
      client.on('message', bytes => {
        let msg
        try { msg = JSON.parse(bytes.toString()) } catch { return client.terminate() }
        if (msg?.deviceId !== deviceId) return
        if (msg.type === 'register') {
          if (dock && dock !== client) return client.terminate()
          clearTimeout(deadline)
          dock = client
          client.send(JSON.stringify({ type: 'registered', deviceId }))
          return
        }
        if (!pending || client !== dock || msg.sessionId !== pending.id) return
        if (msg.type === 'answer' && typeof msg.sdp === 'string' && msg.sdp.startsWith('v=0')) reply(200, msg.sdp)
        if (msg.type === 'end' || msg.type === 'busy') reply(msg.type === 'busy' ? 409 : 502)
      })
    })
  })

  const signaling = createServer({ requestTimeout: 10000 }, async (req, res) => {
    if (req.method !== 'POST' || req.url !== '/offer') return res.writeHead(404).end()
    if (req.headers.authorization !== 'Bearer ' + deviceToken) return res.writeHead(401).end()
    const address = req.socket.remoteAddress
    if (!address || !isIPv4(address)) return res.writeHead(403).end()
    const chunks: Buffer[] = []
    let size = 0
    try {
      for await (const bytes of req) {
        size += bytes.length
        if (size > 65536) return res.writeHead(413).end()
        chunks.push(bytes)
      }
    } catch { return res.destroy() }
    let sdp = Buffer.concat(chunks).toString('utf8')
    if (!sdp.startsWith('v=0') || sdp.includes('\0')) return res.writeHead(400).end()
    // Only forward direct UDP candidates at the address that submitted the offer.
    sdp = sdp.split(/\r?\n/).filter(line => {
      if (!/^a=candidate:/i.test(line)) return true
      const parts = line.split(/\s+/)
      return parts[4] === address && parts[2]?.toLowerCase() === 'udp' && parts[7] === 'host'
    }).join('\r\n')
    if (!dock || dock.readyState !== WebSocket.OPEN) return res.writeHead(503).end()
    if (pending) return res.writeHead(409).end()
    const id = randomUUID()
    const offer = JSON.stringify({ type: 'offer', deviceId, sessionId: id, sdp })
    if (Buffer.byteLength(offer) > 128 * 1024) return res.writeHead(413).end()
    function cancel() {
      if (pending?.id !== id) return
      dock?.send(JSON.stringify({ type: 'end', deviceId, sessionId: id }))
      reply(504)
    }
    pending = { id, response: res, timer: setTimeout(cancel, 15000) }
    res.once('close', cancel)
    dock.send(offer)
  })
  return {
    signaling, control,
    close() {
      reply(503)
      for (const client of registrations.clients) client.terminate()
      registrations.close()
      signaling.close()
      control.close()
    },
  }
}
