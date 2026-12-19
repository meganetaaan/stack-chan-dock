import { once } from 'node:events'
import { test } from 'node:test'
import assert from 'node:assert/strict'
import { WebSocketServer, type WebSocket } from 'ws'
import { listenForPeer } from '../src/peer/hub.js'
import { PeerDevice } from '../src/peer/device.js'

test('authenticated registration survives session end and reconnects after socket loss', { timeout: 8000 }, async t => {
  const server = new WebSocketServer({ host: '127.0.0.1', port: 0 })
  const controller = new AbortController()
  t.after(() => {
    controller.abort()
    server.close()
  })
  await once(server, 'listening')
  const address = server.address()
  assert(typeof address === 'object' && address)
  const deviceId = 'fixture'
  const listening = listenForPeer({
    url: 'ws://127.0.0.1:' + address.port, deviceId, mode: 'ptt', token: 'sample',
  }, controller.signal, async (_, signal) => {
    await once(signal, 'abort')
  }, async () => ({
    sdp: 'answer-sdp',
    device: new PeerDevice({ mode: 'ptt', send() {}, async close() {}, async play() {} }),
  }))
  async function receive(socket: WebSocket) {
    const [data] = await once(socket, 'message')
    return JSON.parse(data.toString())
  }
  for (let connection = 0; connection < 2; connection++) {
    const [socket, req] = await once(server, 'connection')
    assert.equal(req.headers.authorization, 'Bearer sample')
    assert.deepEqual(await receive(socket), { type: 'register', deviceId })
    for (const sessionId of ['a', 'b']) {
      const route = { deviceId, sessionId }
      socket.send(JSON.stringify({ ...route, type: 'offer', deviceId: 'wrong', sessionId: 'foreign', sdp: 'v=0' }))
      socket.send(JSON.stringify({ ...route, type: 'offer', sdp: 'v=0' }))
      assert.deepEqual(await receive(socket), { ...route, type: 'answer', sdp: 'answer-sdp' })
      socket.send(JSON.stringify({ ...route, type: 'end' }))
      assert.deepEqual(await receive(socket), { ...route, type: 'end' })
    }
    socket.close()
  }
  controller.abort()
  await listening
})

test('terminal application failures reach the caller after closing the peer', { timeout: 5000 }, async t => {
  const { NonRetryableError } = await import('../src/retry-policy.js')
  const server = new WebSocketServer({ host: '127.0.0.1', port: 0 })
  t.after(() => { server.close() })
  await once(server, 'listening')
  const address = server.address()
  assert(address && typeof address === 'object')
  let closed = false
  const listening = listenForPeer({
    url: 'ws://127.0.0.1:' + address.port, deviceId: 'fixture', mode: 'ptt', token: 'sample',
  }, t.signal, async () => {
    throw new NonRetryableError('configuration', 'invalid voice configuration')
  }, async () => ({
    sdp: 'answer-sdp',
    device: new PeerDevice({ mode: 'ptt', send() {}, async close() { closed = true }, async play() {} }),
  }))
  const [socket] = await once(server, 'connection')
  await once(socket, 'message')
  socket.send(JSON.stringify({ type: 'offer', deviceId: 'fixture', sessionId: 'a', sdp: 'v=0' }))
  await assert.rejects(listening, /invalid voice configuration/)
  assert.equal(closed, true)
})
