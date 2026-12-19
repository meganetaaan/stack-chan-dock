import assert from 'node:assert/strict'
import test from 'node:test'
import { PeerDevice } from '../src/peer/device.js'

const schema = 'stackchan.event.v1'

function fixture() {
  let now = 0
  let seq = 0
  const turns: Uint8Array[] = []
  const sent: { type: string; id: string; data: Record<string, unknown> }[] = []
  const device = new PeerDevice({
    now: () => now, mode: 'ptt', send: json => sent.push(JSON.parse(json)),
    onTurn: pcm => turns.push(pcm), async play() {}, async close() {},
  })
  function wire(type: string, data: unknown) {
    return device.receiveControl(JSON.stringify({ label: 'rtvi-ai', id: String(++seq), type, data }))
  }
  function press(action: string, n = 1, prefix = 'deadbeef') {
    const type = 'ptt.' + action
    return wire('ui-event', {
      event: 'stackchan.' + type,
      payload: { schema, type, source: 'button', turnId: 'ptt-' + prefix + '-' + n },
    })
  }
  function frame(ms: number, value = 0) {
    now += ms
    device.receivePcm({ data: Buffer.alloc(ms * 32, value), sampleRate: 16000, format: 's16le', channels: 1 })
  }
  assert.equal(press('start'), false)
  assert.equal(wire('client-ready', { version: '2.5.0', about: { library: 'test' } }), true)
  assert.equal(sent[0]?.id, '2')
  return { device, sent, wire, press, frame, turns }
}

test('RTVI rejects mismatches and correlates both pending and repeated requests', async () => {
  const { device, wire, sent } = fixture()
  let calls = 0
  device.onConversationRequest(() => calls++)
  const d = { schema, type: 'conversation.start', requestId: 'a', gesture: 'forwardSwipe', source: 'headTouch' }
  const t = 'stackchan.conversation.start'
  assert.equal(wire('client-message', { t, d: { ...d, schema: 'unknown' } }), false)
  assert.equal(wire('client-message', { t: 'stackchan.conversation.stop', d }), false)
  wire('client-message', { t, d })
  wire('client-message', { t, d })
  const result = { schema, type: 'conversation.result', requestId: 'a', success: false, state: 'blocked' } as const
  await device.sendConversationResult(result)
  wire('client-message', { t, d })
  assert.equal(calls, 1)
  assert.deepEqual(sent.slice(1).map(m => m.id), ['5', '6', '7'])
  for (const message of sent.slice(1)) assert.deepEqual(message.data, { t, d: result })
})

test('PTT retains preroll, resets silence after late speech and ignores stale terminals', () => {
  const { press, frame, turns } = fixture()
  frame(20, 5)
  assert.ok(press('start'))
  assert.ok(!press('start'))
  frame(700)
  assert.ok(!press('finish', 2))
  assert.ok(press('finish'))
  assert.ok(!press('cancel'))
  assert.ok(!press('start', 2))
  frame(100)
  frame(20, 7)
  frame(110)
  assert.equal(turns.length, 0)
  frame(10)
  frame(20)
  assert.equal(turns.length, 1)
  assert.equal(turns[0]?.[0], 5)
  assert.equal(turns[0]?.[820 * 32], 7)
  assert.ok(!press('start', 2))
  assert.ok(!press('start', 3, 'aaaaaaaa'))
  assert.ok(!press('start', 4294967296))
  assert.ok(press('start', 3))
  frame(20, 9)
  press('finish', 3)
  frame(200)
  assert.equal(turns[1]?.[20 * 32], 9)
  assert.ok(turns[1]?.every(byte => byte === 0 || byte === 9))
})

test('PTT separates no speech from missing packets, cancellation and disconnect', async context => {
  context.mock.timers.enable({ apis: ['setTimeout'] })
  const { device, sent, press, frame, turns } = fixture()
  press('start')
  frame(20, 2)
  press('cancel')
  frame(20, 3)
  press('start', 2)
  frame(20, 8) // late voiced packet from the cancelled turn
  press('finish', 2)
  frame(400)
  assert.equal(sent.at(-1)?.data.status, 'no-speech')
  press('start', 3)
  frame(20, 2)
  press('finish', 3)
  context.mock.timers.tick(1000)
  assert.equal(sent.at(-1)?.data.status, 'timeout')
  press('start', 4)
  frame(20, 2)
  press('finish', 4)
  await device.close()
  frame(400)
  assert.ok(!press('start', 5))
  assert.equal(turns.length, 0)
})

test('concurrent close callers wait for the same transport teardown', async () => {
  let finish!: () => void
  const teardown = new Promise<void>(resolve => { finish = resolve })
  let calls = 0
  const device = new PeerDevice({
    mode: 'ptt', send() {}, async play() {},
    async close() { calls++; await teardown },
  })
  const first = device.close()
  const second = device.close()
  assert.equal(first, second)
  finish()
  await Promise.all([first, second])
  assert.equal(calls, 1)
})
