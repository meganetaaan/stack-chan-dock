import assert from 'node:assert/strict'
import { once } from 'node:events'
import { test } from 'node:test'
import WebSocket from 'ws'
import { createLanHub } from '../src/peer/lan-hub.js'

test('LAN hub authenticates both sides, binds answers to sessions and excludes foreign candidates', { timeout: 6000 }, async t => {
  const deviceKey = 'd'.repeat(32)
  const dockKey = 'k'.repeat(32)
  const hub = createLanHub('board', deviceKey, dockKey)
  t.after(() => hub.close())
  async function bind(server: typeof hub.control) {
    server.listen(0, '127.0.0.1')
    await once(server, 'listening')
    const address = server.address()
    assert(address && typeof address === 'object')
    return '127.0.0.1:' + address.port
  }
  const control = await bind(hub.control)
  const url = 'http://' + await bind(hub.signaling) + '/offer'
  const offer = (key = deviceKey) => fetch(url, {
    method: 'POST', headers: { Authorization: 'Bearer ' + key },
    body: 'v=0\r\na=candidate:1 1 udp 123 127.0.0.1 4001 typ host\r\na=candidate:2 1 udp 123 192.0.2.5 4002 typ host\r\n',
  })
  assert.equal((await offer(dockKey)).status, 401)
  assert.equal((await offer()).status, 503)
  const connect = (key: string) => new WebSocket('ws://' + control + '/dock', {
    headers: { Authorization: 'Bearer ' + key },
  })
  await once(connect(deviceKey), 'error')
  const dock = connect(dockKey)
  await once(dock, 'open')
  const send = (type: string, sessionId?: string) =>
    dock.send(JSON.stringify({ type, deviceId: 'board', sessionId, sdp: 'v=0\r\n' }))
  const receive = async () => JSON.parse((await once(dock, 'message'))[0].toString())
  send('register')
  assert.equal((await receive()).type, 'registered')
  for (const large of ['あ'.repeat(24000), '\u0001'.repeat(32000)]) {
    const res = await fetch(url, {
      method: 'POST', headers: { Authorization: 'Bearer ' + deviceKey }, body: 'v=0\r\ns=' + large,
    })
    assert.equal(res.status, 413)
  }
  const response = offer()
  const request = await receive()
  assert.match(request.sdp, /127\.0\.0\.1/)
  assert.doesNotMatch(request.sdp, /192\.0\.2\.5/)
  send('answer', 'stale')
  assert.equal((await offer()).status, 409)
  send('answer', request.sessionId)
  assert.equal(await (await response).text(), 'v=0\r\n')
  const pending = offer()
  await receive()
  dock.close()
  assert.equal((await pending).status, 503)
})
