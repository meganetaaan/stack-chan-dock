import { EventEmitter, once } from 'node:events'
import { afterEach, expect, it, vi } from 'vitest'
import { PeerDevice } from '../src/peer/device.js'
import { listenForPeer } from '../src/peer/hub.js'
import { dockSocketUrl, lanSdp } from '../src/peer/provider.js'

const sockets: FixtureSocket[] = []
class FixtureSocket extends EventEmitter {
  static OPEN = 1
  readyState = 1
  messages: unknown[] = []
  constructor(readonly url: URL, readonly options: object) {
    super()
    sockets.push(this)
    queueMicrotask(() => this.emit('open'))
  }
  send(data: string) { this.messages.push(JSON.parse(data)) }
  receive(value: object) { this.emit('message', Buffer.from(JSON.stringify(value)), false) }
  terminate() {
    this.readyState = 3
    this.emit('close')
  }
}
vi.mock('ws', () => ({ get default() { return FixtureSocket } }))
vi.mock('../src/peer/rtc.js', () => ({ answerPeer: vi.fn() }))
afterEach(() => {
  vi.unstubAllGlobals()
  vi.useRealTimers()
  sockets.length = 0
})

const sdp = 'v=0\r\na=candidate:1 1 udp 123 192.168.1.2 4242 typ host\r\n'

it('only sends private UDP host candidates over the device path', () => {
  const relay = sdp.replace('typ host', 'typ relay')
  const tcp = sdp.replace('udp', 'tcp')
  const external = sdp.replace('192.168.1.2', '203.0.113.25')
  expect(lanSdp(sdp + [relay, tcp, external].map(x => x.slice(5)).join(''))).toBe(sdp)
  for (const offer of [relay, tcp, external]) expect(() => lanSdp(offer)).toThrow()
  expect(() => lanSdp(sdp, '10.0.0.1')).toThrow()
})

it('rejects insecure ticket endpoints and fails closed on missing ticket', async () => {
  const request = vi.fn(async () => Response.json({}))
  vi.stubGlobal('fetch', request)
  const signal = new AbortController().signal
  for (const origin of ['http://localhost', 'https://u@hub.test', 'https://hub.test/path']) {
    await expect(dockSocketUrl(new URL(origin), 'secret', signal)).rejects.toThrow()
  }
  expect(request).not.toHaveBeenCalled()
  await expect(dockSocketUrl(new URL('https://hub.test'), 'secret', signal)).rejects.toThrow(/ticket/)
})

it('renews tickets after heartbeat loss, aborts the peer, and registers again', async () => {
  vi.useFakeTimers()
  let counter = 0
  const request = vi.fn(async () => Response.json({ ticket: 't' + ++counter }))
  vi.stubGlobal('fetch', request)
  const controller = new AbortController()
  const close = vi.fn(async () => {})
  const deviceId = 'board'
  const offer = { deviceId, type: 'offer', sdp, sessionId: 'session' }
  const answer = vi.fn(async () => ({
    sdp,
    device: new PeerDevice({ mode: 'ptt', send() {}, close, async play() {} }),
  }))
  const done = listenForPeer({
    url: 'https://hub.test', deviceId, mode: 'ptt', token: 'secret',
    provider: { address: '192.168.1.2', log() {} },
  }, controller.signal, async (device, signal) => {
    if (!(device instanceof PeerDevice)) throw new Error('Missing peer')
    device.receiveControl(JSON.stringify({
      label: 'rtvi-ai', id: '1', type: 'client-ready', data: { version: '2.5.0', about: { library: 'test' } },
    }))
    await once(signal, 'abort')
  }, answer)
  try {
    await vi.advanceTimersByTimeAsync(0)
    expect(request).toHaveBeenCalledWith(new URL('https://hub.test/provider/v1/ticket'),
      expect.objectContaining({ method: 'POST', redirect: 'error', headers: { Authorization: 'Bearer secret' } }))
    const socket = sockets[0]!
    expect(socket.url.href).toBe('wss://hub.test/provider/v1/dock?ticket=t1')
    expect(socket.options).not.toHaveProperty('headers')
    expect(socket.messages).toEqual([{ type: 'register', deviceId, capabilities: ['webrtc.ptt.v1'], maxConcurrency: 1 }])
    socket.receive({ type: 'registered', deviceId })
    socket.receive({ ...offer, deviceId: 'unknown' })
    expect(answer).not.toHaveBeenCalled()
    socket.receive(offer)
    await vi.advanceTimersByTimeAsync(10000)
    expect(socket.messages.slice(1)).toEqual([{ ...offer, type: 'answer' }, { type: 'ping' }])
    socket.receive({ type: 'pong' })
    await vi.advanceTimersByTimeAsync(30000)
    expect(close).not.toHaveBeenCalled()
    await vi.advanceTimersByTimeAsync(5000)
    expect(close).toHaveBeenCalledOnce()
    await vi.waitFor(() => expect(sockets[1]?.url.search).toBe('?ticket=t2'), { timeout: 3000 })
  } finally {
    controller.abort()
    await done
  }
})
