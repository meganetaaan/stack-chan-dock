import { readFileSync } from 'node:fs'
import { setTimeout as sleep } from 'node:timers/promises'
import { gemmaInput } from '../dist/src/conversation/gemma.js'
import { configuredIrodori } from '../dist/src/audio/irodori.js'
import { localRecognition, localReply, haruka } from '../dist/src/conversation/local.js'

const [wav, keyFile, routes = 'direct', repeats = '1', asrDir] = process.argv.slice(2)
const file = readFileSync(wav)
function readPcm(wav) {
  const tag = offset => wav.toString('ascii', offset, offset + 4)
  if (tag(0) !== 'RIFF' || tag(8) !== 'WAVE') throw Error('Expected RIFF WAVE')
  const end = wav.readUInt32LE(4) + 8
  if (end > wav.length) throw Error('Truncated WAV')
  let format, data
  for (let i = 12; i + 8 <= end;) {
    const size = wav.readUInt32LE(i + 4)
    const start = i + 8
    if (start + size > end) throw Error('Truncated WAV chunk')
    if (tag(i) === 'fmt ') format = wav.subarray(start, start + size)
    if (tag(i) === 'data') data = wav.subarray(start, start + size)
    i = start + size + (size & 1)
  }
  if (!format || format.length < 16 || format.readUInt16LE(0) !== 1 ||
      format.readUInt16LE(2) !== 1 || format.readUInt32LE(4) !== 16000 ||
      format.readUInt16LE(14) !== 16 || !data?.length || data.length % 2) {
    throw Error('Expected mono 16 kHz PCM16')
  }
  return data
}
const pcm = readPcm(file)
const key = readFileSync(keyFile, 'utf8').trim()
const voice = configuredIrodori()
if (!voice) throw Error('Missing Irodori configuration')
for (let trial = 1; trial <= Number(repeats); trial++) {
  for (const route of routes.split(',')) {
    const signal = AbortSignal.timeout(60000)
    const start = performance.now()
    const elapsed = () => Math.round(performance.now() - start)
    const events = []
    const input = route === 'legacy' ? null : gemmaInput(key, signal, event => events.push([elapsed(), event]))
    for (let i = 0; i < pcm.length; i += 640) {
      const frame = pcm.subarray(i, i + 640)
      await sleep(Math.max(0, start + (i + frame.length) / 32 - performance.now()))
      if (route === 'direct') input.append(frame)
    }
    const released = elapsed()
    if (route === 'batch') input.append(pcm)
    const reply = input ? await input.commit() : await localReply([
      { role: 'user', content: await localRecognition(asrDir)(pcm, signal) },
    ], signal)
    const generated = elapsed() - released
    let first, bytes = 0, peak = 0
    for await (const chunk of (input ? voice : haruka)(reply, signal)) {
      first ??= elapsed() - released
      bytes += chunk.data.length
      const bytesView = Buffer.from(chunk.data)
      for (let n = 0; n < bytesView.length; n += 2) peak = Math.max(peak, Math.abs(bytesView.readInt16LE(n)))
    }
    console.log(JSON.stringify({ trial, route, released, generated, first, reply, bytes, peak, events }))
    if (!peak || !reply.trim()) throw Error('Empty result')
  }
}
