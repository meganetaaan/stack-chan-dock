import assert from 'node:assert/strict'
import { once } from 'node:events'
import test from 'node:test'
import { WebSocketServer } from 'ws'
import { gemmaInput } from '../src/conversation/gemma.js'

test('Gemma receives live frames in order, no commit on cancel and one generation after release', { timeout: 5000 }, async t => {
  const server = new WebSocketServer({ host: '127.0.0.1', port: 0 })
  t.after(() => {
    for (const client of server.clients) client.terminate()
    server.close()
  })
  await once(server, 'listening')
  const address = server.address()
  assert(address && typeof address === 'object')
  for (const cancel of [true, false]) {
    const input = gemmaInput('test-key', t.signal, () => {}, address.port)
    input.append(Buffer.alloc(7680, 1))
    const [ws, request] = await once(server, 'connection')
    assert.equal(request.url, '/v1/realtime')
    assert.equal(request.headers.authorization, 'Bearer test-key')
    const events: string[] = []
    const bytes: Buffer[] = []
    const send = (type: string, fields = {}) => ws.send(JSON.stringify({ type, ...fields }))
    ws.on('message', (data: Buffer) => {
      const event = JSON.parse(data.toString())
      events.push(event.type)
      if (event.type === 'session.update') {
        assert.equal(event.session.audio.input.turn_detection, null)
        send('session.updated')
      }
      if (event.type === 'input_audio_buffer.append') bytes.push(Buffer.from(event.audio, 'base64'))
      if (event.type === 'response.create') {
        send('input_audio_buffer.committed')
        send('response.created')
        send('response.output_text.delta', { delta: '五つです。' })
        send('response.done', { response: { status: 'completed' } })
      }
    })
    send('session.created')
    while (!bytes.length) await once(ws, 'message')
    assert.deepEqual(events, ['session.update', 'input_audio_buffer.append'])
    input.append(Buffer.alloc(640, 2))
    if (cancel) {
      input.cancel()
      await once(ws, 'close')
      assert.equal(events.length, 2)
    } else {
      const result = input.commit()
      assert.equal(input.commit(), result)
      assert.equal(await result, '五つです。')
      assert.deepEqual(bytes, [Buffer.alloc(7680, 1), Buffer.alloc(640, 2)])
      assert.deepEqual(events.slice(2), ['input_audio_buffer.append', 'input_audio_buffer.commit', 'response.create'])
    }
  }
})
