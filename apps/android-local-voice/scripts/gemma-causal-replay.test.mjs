import assert from 'node:assert/strict'
import test from 'node:test'
import { readCanonicalWav, sendPttTurn } from './gemma-causal-replay.mjs'

function fixture(size) {
  const wav = Buffer.alloc(44 + size)
  wav.write('RIFF', 0)
  wav.writeUInt32LE(wav.length - 8, 4)
  wav.write('WAVEfmt ', 8)
  wav.writeUInt32LE(16, 16)
  wav.writeUInt16LE(1, 20)
  wav.writeUInt16LE(1, 22)
  wav.writeUInt32LE(16_000, 24)
  wav.writeUInt32LE(32_000, 28)
  wav.writeUInt16LE(2, 32)
  wav.writeUInt16LE(16, 34)
  wav.write('data', 36)
  wav.writeUInt32LE(size, 40)
  for (let i = 44; i < wav.length; ++i) wav[i] = i % 251
  return wav
}

test('both input schedules retain every sample and commit once after release', async () => {
  const pcm = readCanonicalWav(fixture(16_480))
  for (const mode of ['batch', 'incremental']) {
    let ms = 1000
    const sent = []
    const stamp = await sendPttTurn({
      pcm, mode, chunkMs: 240, now: () => ms, sleep: async wait => { ms += wait },
      send: event => sent.push({ ...event, ms }),
    })
    assert.equal(stamp.releaseMs, 1515)
    assert.equal(stamp.appendsBeforeRelease, mode === 'batch' ? 0 : 2)
    assert.equal(stamp.bytesBeforeRelease, mode === 'batch' ? 0 : 15_360)
    assert.deepEqual(sent.slice(-2).map(e => [e.type, e.ms]),
      [['input_audio_buffer.commit', 1515], ['response.create', 1515]])
    const inputs = sent.slice(0, -2)
    assert.deepEqual(inputs.map(e => e.ms), mode === 'batch' ? [1515] : [1240, 1480, 1515])
    assert(inputs.every(e => e.type === 'input_audio_buffer.append'))
    assert.deepEqual(Buffer.concat(inputs.map(e => Buffer.from(e.audio, 'base64'))), pcm)
  }
})

test('rejects formats which would change the model input', () => {
  const wav = fixture(100)
  wav.writeUInt32LE(24_000, 24)
  assert.throws(() => readCanonicalWav(wav), /canonical/)
  assert.throws(() => readCanonicalWav(fixture(101)), /canonical/)
})
