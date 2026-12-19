import assert from 'node:assert/strict'
import { createServer } from 'node:http'
import test from 'node:test'
import { configuredIrodori } from '../src/audio/irodori.js'

test('Irodori backend is opt-in and only targets loopback', () => {
  assert.equal(configuredIrodori({}), undefined)
  for (const input of ['http://192.168.0.5', 'file:///tmp/a', 'http://127.0.0.1/a']) {
    assert.throws(() => configuredIrodori({ STACKCHAN_IRODORI_URL: input }))
  }
})

test('Irodori HTTP client preserves odd transport fragments and posts only assistant text', async () => {
  let posted: Record<string, unknown> | undefined
  const server = createServer(async (request, response) => {
    assert.equal(request.url, '/v1/audio/speech')
    assert.equal(request.method, 'POST')
    const input: Buffer[] = []
    for await (const bytes of request) input.push(bytes)
    posted = JSON.parse(Buffer.concat(input).toString())
    response.writeHead(200, { 'X-Sample-Rate': '24000', 'Content-Type': 'audio/pcm' })
    response.write(Buffer.from([0x34]))
    setTimeout(() => response.end(Buffer.from([0x12, 0xff, 0xff])), 10)
  })
  await new Promise<void>((resolve) => server.listen(0, '127.0.0.1', resolve))
  try {
    const address = server.address()
    assert.ok(address && typeof address !== 'string')
    const client = configuredIrodori({ STACKCHAN_IRODORI_URL: 'http://127.0.0.1:' + address.port })
    assert.ok(client)
    const buffers: Buffer[] = []
    for await (const chunk of client('了解です。すぐ確認します。', new AbortController().signal)) {
      assert.equal(chunk.sampleRate, 24_000)
      assert.equal(chunk.data.byteLength % 2, 0)
      buffers.push(Buffer.from(chunk.data))
    }
    assert.deepEqual(Buffer.concat(buffers), Buffer.from([0x34, 0x12, 0xff, 0xff]))
    assert.deepEqual(posted?.input, '了解です。すぐ確認します。')
    assert.equal(posted?.model, 'irodori-tts-v5-pdd2')
    assert.equal(posted?.voice, 'dock')
    assert.equal(Object.hasOwn(posted ?? {}, 'voice_caption'), false)
  } finally {
    await new Promise<void>((resolve, reject) => server.close((error) => error ? reject(error) : resolve()))
  }
})

test('Irodori does not time out while the speaker applies backpressure', async () => {
  const server = createServer((_request, response) => {
    response.writeHead(200, { 'X-Sample-Rate': '24000', 'Content-Type': 'audio/pcm' })
    response.end(Buffer.alloc(8_192, 0x42))
  })
  await new Promise<void>((resolve) => server.listen(0, '127.0.0.1', resolve))
  try {
    const address = server.address()
    assert.ok(address && typeof address !== 'string')
    const client = configuredIrodori({ STACKCHAN_IRODORI_URL: 'http://127.0.0.1:' + address.port }, 250)
    assert.ok(client)
    let sampleBytes = 0
    for await (const chunk of client('了解です。', new AbortController().signal)) {
      sampleBytes += chunk.data.byteLength
      await new Promise<void>((resolve) => setTimeout(resolve, 350))
    }
    assert.equal(sampleBytes, 8_192)
  } finally {
    server.closeAllConnections()
    await new Promise<void>((resolve, reject) => server.close((error) => error ? reject(error) : resolve()))
  }
})

test('Irodori times out when the server stops sending PCM', async () => {
  const server = createServer((_request, response) => {
    response.writeHead(200, { 'X-Sample-Rate': '24000', 'Content-Type': 'audio/pcm' })
    response.write(Buffer.from([1, 0]))
  })
  await new Promise<void>((resolve) => server.listen(0, '127.0.0.1', resolve))
  try {
    const address = server.address()
    assert.ok(address && typeof address !== 'string')
    const client = configuredIrodori({ STACKCHAN_IRODORI_URL: 'http://127.0.0.1:' + address.port }, 250)
    assert.ok(client)
    let sampleBytes = 0
    await assert.rejects(async () => {
      for await (const chunk of client('了解です。', new AbortController().signal)) sampleBytes += chunk.data.byteLength
    }, /Irodori transport stalled/)
    assert.equal(sampleBytes, 2)
  } finally {
    server.closeAllConnections()
    await new Promise<void>((resolve, reject) => server.close((error) => error ? reject(error) : resolve()))
  }
})
