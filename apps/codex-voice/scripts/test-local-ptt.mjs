import assert from 'node:assert/strict'
import { setTimeout as wait } from 'node:timers/promises'
import { RTCPeerConnection, MediaStreamTrack, useOPUS } from 'werift'
import { Deferred } from '../dist/src/async.js'
import { answerPeer } from '../dist/src/peer/rtc.js'
import { haruka, localRecognition, localReply, runLocalConversation } from '../dist/src/conversation/local.js'
import { resamplePcmChunks, pcmChunk } from '../dist/src/audio/pcm.js'
import { OpusRtpAudioDecoder, OpusRtpAudioSender, createWebRtcOpusEncoder, opusPayloadTypeFromSdp } from '../dist/src/audio/webrtc.js'

const signal = AbortSignal.timeout(90000)
const recognize = localRecognition(process.argv[2])
const client = new RTCPeerConnection({
  iceServers: [], bundlePolicy: 'max-bundle', iceAdditionalHostAddresses: ['127.0.0.1'],
  codecs: { audio: [useOPUS({ channels: 2 })] },
})
const encoder = await createWebRtcOpusEncoder()
const decoder = await OpusRtpAudioDecoder.create()
const track = new MediaStreamTrack({ kind: 'audio' })
client.addTrack(track)
const channel = client.createDataChannel('oai-events', { ordered: true })
let seq = 0
function send(type, data) {
  channel.send(JSON.stringify({ label: 'rtvi-ai', type, id: String(++seq), data }))
}
function press(type) {
  send('ui-event', {
    event: 'stackchan.' + type,
    payload: { schema: 'stackchan.event.v1', type, source: 'button', turnId: 'ptt-11223344-1' },
  })
}
const ready = new Deferred()
const done = new Deferred()
const frames = []
let generated = ''
const reference = []
async function* speak(text, signal) {
  generated = text
  for await (const chunk of haruka(text, signal)) {
    reference.push(chunk.data)
    yield chunk
  }
}

// Compare 20 ms energy envelopes, allowing leading silence and codec delay.
function envelope(bytes, step) {
  const result = []
  for (let i = 0; i + step <= bytes.length; i += step) {
    let energy = 0
    for (let j = i; j < i + step; j += 2) energy += bytes.readInt16LE(j) ** 2
    result.push(Math.sqrt(energy / step))
  }
  return result
}
function similarity(source, output) {
  const norm = values => Math.sqrt(values.reduce((sum, x) => sum + x*x, 0))
  const denominator = norm(source) * norm(output)
  let best = 0
  for (let offset = -5; offset < output.length; offset++) {
    let dot = 0
    for (let i = 0; i < source.length; i++) dot += source[i] * (output[i + offset] ?? 0)
    best = Math.max(best, dot / denominator)
  }
  return best
}
let speaking = false
channel.onopen = () => send('client-ready', { version: '2.5.0', about: { library: 'test' } })
channel.onMessage.subscribe(json => {
  const message = JSON.parse(json)
  if (message.data.status === 'Speaking...') speaking = true
  if (message.data.status === 'Hold to talk') done.resolve()
})
client.onTrack.subscribe(remote => remote.onReceiveRtp.subscribe(packet => {
  const decoded = decoder.decode(packet)
  if (speaking) frames.push(Buffer.from(decoded.data))
}))
const offer = await client.createOffer()
for (const ice of client.iceTransports) Reflect.deleteProperty(ice.connection, 'stunServer')
await client.setLocalDescription(offer)
const { sdp, device } = await answerPeer(client.localDescription.sdp, signal)
const sender = new OpusRtpAudioSender(track, { encoder, payloadType: opusPayloadTypeFromSdp(sdp) })
signal.addEventListener('abort', () => done.reject(signal.reason))
try {
  await client.setRemoteDescription({ type: 'answer', sdp })
  await device.connect(signal)
  const run = runLocalConversation(device, signal, { recognize, reply: localReply, speak }, line => {
    console.log(line)
    if (line === 'PTT ready') ready.resolve()
  })
  await ready.promise
  sender.start()
  for await (const chunk of haruka('日本で一番高い山の名前を教えてください。', signal)) {
    press('ptt.start')
    const started = performance.now()
    for (let i = 0; i < chunk.data.length; i += 960) {
      sender.push(pcmChunk(chunk.data.subarray(i, i + 960), 24000))
      await wait(Math.max(0, started + (i + 960) / 48 - performance.now()))
    }
  }
  press('ptt.finish')
  await done.promise
  sender.stop()
  await device.close()
  await run
  const pcm = []
  async function* playback() { yield pcmChunk(Buffer.concat(frames), 48000) }
  for await (const chunk of resamplePcmChunks(playback(), 16000)) pcm.push(chunk.data)
  const text = await recognize(Buffer.concat(pcm), signal)
  console.log('Received over Opus:', text)
  assert.match(generated, /富士山/)
  const score = similarity(envelope(Buffer.concat(reference), 960), envelope(Buffer.concat(frames), 1920))
  console.log('TTS / decoded Opus energy similarity', score)
  assert.ok(score > 0.9, 'decoded speech must track the generated waveform')
  assert.ok(text.trim().length > 0)
  if (!text.includes('富士山')) console.warn('ASR spelling mismatch:', text)
} finally {
  sender.stop()
  await client.close()
  await device.close()
  encoder.free()
  decoder.close()
}
