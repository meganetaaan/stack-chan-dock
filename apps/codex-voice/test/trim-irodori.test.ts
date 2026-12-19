import test from 'node:test'
import assert from 'node:assert/strict'
import { trimIrodoriEnd } from '../src/audio/trim-irodori.js'
import { pcmChunk } from '../src/audio/pcm.js'

test('Irodori keeps pauses and soft speech, trims only the trailing quiet frames', async () => {
  const loud = Buffer.alloc(960, 9)
  const quiet = Buffer.alloc(960 * 20, 1)
  for (const input of [quiet, Buffer.concat([loud, quiet, loud, quiet])]) {
    const speech = trimIrodoriEnd(async function* () {
      for (let i = 0; i < input.length; i += 718) yield pcmChunk(input.subarray(i, i + 718), 24000)
    })
    const chunks = []
    for await (const chunk of speech('', new AbortController().signal)) chunks.push(chunk.data)
    assert.deepEqual(Buffer.concat(chunks), input === quiet ? input : input.subarray(0, -14 * 960))
  }
})

test('a long quiet tail still loses its last two seconds', async () => {
  const speech = trimIrodoriEnd(async function* () {
    yield pcmChunk(Buffer.alloc(960, 12), 24000)
    yield pcmChunk(Buffer.alloc(960 * 150), 24000)
  })
  let bytes = 0
  for await (const chunk of speech('', new AbortController().signal)) bytes += chunk.data.length
  assert.equal(bytes, 51 * 960)
})
