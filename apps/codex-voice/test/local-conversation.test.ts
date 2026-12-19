import assert from 'node:assert/strict'
import test from 'node:test'
import { setImmediate } from 'node:timers/promises'
import { Deferred } from '../src/async.js'
import { pcmChunk } from '../src/audio/pcm.js'
import { runLocalConversation, type TurnServices } from '../src/conversation/local.js'
import { PeerDevice } from '../src/peer/device.js'

async function setup(services: TurnServices) {
  let now = 0
  let seq = 0
  const played: number[] = []
  const ready = new Deferred<void>()
  const idle = new Deferred<void>()
  const device = new PeerDevice({
    mode: 'ptt', now: () => now, async close() {},
    send(json) {
      if (JSON.parse(json).data.status === 'Hold to talk') idle.resolve()
    },
    async play(chunks) {
      for await (const chunk of chunks) played.push(chunk.data[0]!)
    },
  })
  const send = (type: string, data: unknown) => device.receiveControl(JSON.stringify({
    label: 'rtvi-ai', id: String(++seq), type, data,
  }))
  send('client-ready', { version: '2.5.0', about: { library: 'stackchan' } })
  const done = runLocalConversation(device, new AbortController().signal, services, event => {
    if (event === 'PTT ready') ready.resolve()
  })
  await ready.promise
  function press(type: string, turn: number) {
    return send('ui-event', {
      event: 'stackchan.ptt.' + type,
      payload: { schema: 'stackchan.event.v1', type: 'ptt.' + type, source: 'button', turnId: 'ptt-12345678-' + turn },
    })
  }
  function speak(turn: number) {
    assert(press('start', turn))
    device.receivePcm(pcmChunk(Buffer.alloc(640, 10), 16000))
    assert(press('finish', turn))
    now += 220
    device.receivePcm(pcmChunk(Buffer.alloc(7040), 16000))
  }
  return { speak, press, played, idle, advance(ms: number) { now += ms }, async close() { await device.close(); await done } }
}

test('only committed turns go to the model and its reply reaches the speaker once', { timeout: 4000 }, async () => {
  const requests: string[][] = []
  const session = await setup({
    async recognize() { return 'こんにちは' },
    async reply(messages) {
      requests.push(messages.map(m => m.content))
      return 'やあ'
    },
    async *speak(text) {
      assert.equal(text, 'やあ')
      yield pcmChunk(Buffer.alloc(960, 7), 24000)
    },
  })
  assert(session.press('start', 1))
  assert(session.press('cancel', 1))
  session.advance(400) // allow cancelled audio to drain
  session.speak(2)
  assert(!session.press('finish', 2))
  assert(!session.press('start', 3))
  await session.idle.promise
  await setImmediate()
  session.speak(4)
  await setImmediate()
  assert.deepEqual(requests, [['こんにちは'], ['こんにちは', 'やあ', 'こんにちは']])
  assert.deepEqual(session.played, [7, 7])
  await session.close()
})

test('disconnect while recognizing suppresses the reply and playback', { timeout: 3000 }, async () => {
  const response = new Deferred<string>()
  let calls = 0
  const session = await setup({
    recognize: () => response.promise,
    async reply() { calls++; return 'unexpected' },
    async *speak() { yield pcmChunk(Buffer.alloc(960, 1), 24000) },
  })
  session.speak(1)
  await session.close()
  response.resolve('late')
  await setImmediate()
  assert.equal(calls, 0)
  assert.deepEqual(session.played, [])
})

test('direct audio is appended during recording, committed once after drain and cancelled on disconnect', { timeout: 4000 }, async () => {
  const events: string[] = []
  const session = await setup({
    openInput() {
      return {
        append(pcm) { events.push('append ' + pcm.length) },
        async commit() { events.push('commit'); return '五つです。' },
        cancel() { events.push('cancel') },
      }
    },
    async *speak(text) {
      events.push(text)
      yield pcmChunk(Buffer.alloc(960, 8), 24000)
    },
  })
  assert(session.press('start', 1))
  assert(session.press('cancel', 1))
  assert.deepEqual(events, ['cancel'])
  session.advance(400) // allow cancelled audio to drain
  session.speak(2)
  assert(!session.press('finish', 2))
  await session.idle.promise
  await setImmediate()
  assert.deepEqual(events, ['cancel', 'append 640', 'append 7040', 'commit', '五つです。'])
  assert.deepEqual(session.played, [8])
  assert(session.press('start', 3))
  await session.close()
  assert.equal(events.at(-1), 'cancel')
})
