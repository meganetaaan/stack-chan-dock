import { ConversationSessionController } from '../src/conversation/session-controller.js'
import assert from 'node:assert/strict'
import test from 'node:test'
import { MediaStreamTrack, RTCPeerConnection, useOPUS } from 'werift'
import { Deferred, delay } from '../src/async.js'
import { decodePcm16Le, encodePcm16Le, pcmChunk } from '../src/audio/pcm.js'
import {
  createWebRtcOpusEncoder, opusPayloadTypeFromSdp, OpusRtpAudioDecoder, OpusRtpAudioSender,
} from '../src/audio/webrtc.js'
import { once } from 'node:events'
import { WebSocketServer } from 'ws'
import type { StackChanDevice } from '../src/types.js'
import { answerPeer } from '../src/peer/rtc.js'
import { listenForPeer } from '../src/peer/hub.js'

for (const mode of ['auto', 'ptt'] as const) test(mode + ' negotiates ordered RTVI and duplex Opus with idle silence', { timeout: 20000 }, async t => {
  const client = new RTCPeerConnection({
    iceServers: [], bundlePolicy: 'max-bundle',
    iceAdditionalHostAddresses: ['127.0.0.1'],
    codecs: { audio: [useOPUS({ channels: 2 })] },
  })
  const track = new MediaStreamTrack({ kind: 'audio' })
  client.addTrack(track)
  const dc = client.createDataChannel('rtvi', { ordered: true })
  if (mode === 'ptt') {
    // Emulate the CoreS3 waiting for SCTP INIT after initiating DTLS.
    Object.defineProperty(client.sctpTransport!, 'isServer', { value: true })
  }
  const responses = new Map<string, Deferred<boolean>>()
  const ready = new Deferred<void>()
  dc.onMessage.subscribe(data => {
    const message = JSON.parse(data.toString())
    if (message.type === 'bot-ready') ready.resolve()
    if (message.type === 'server-response') responses.get(message.id)?.resolve(message.data.d.success)
  })
  dc.onopen = () => dc.send(JSON.stringify({
    id: '1', label: 'rtvi-ai', type: 'client-ready',
    data: { version: '2.5.0', about: { library: 'test' } },
  }))
  let sender: OpusRtpAudioSender | undefined
  const encoder = await createWebRtcOpusEncoder()
  const decoder = await OpusRtpAudioDecoder.create()
  const silence = new Deferred<void>()
  let speech = new Deferred<void>()
  const audible = (bytes: Uint8Array) => decodePcm16Le(bytes).some(sample => Math.abs(sample) > 1000)
  client.onTrack.subscribe(remote => remote.onReceiveRtp.subscribe(packet => {
    if (audible(decoder.decode(packet).data)) speech.resolve()
    else silence.resolve()
  }))
  const signal = AbortSignal.any([t.signal, AbortSignal.timeout(15000)])
  t.after(async () => {
    sender?.stop()
    await client.close()
    encoder.free()
    decoder.close()
  })
  const offer = await client.createOffer()
  for (const ice of client.iceTransports) Reflect.deleteProperty(ice.connection, 'stunServer')
  await client.setLocalDescription(offer)
  const hub = new WebSocketServer({ host: '127.0.0.1', port: 0 })
  t.after(() => { hub.close() })
  await once(hub, 'listening')
  const address = hub.address()
  assert(address && typeof address === 'object')
  const attached = new Deferred<StackChanDevice>()
  const stop = new AbortController()
  const listening = listenForPeer({
    url: 'ws://127.0.0.1:' + address.port, deviceId: 'test', token: 'test', mode,
  }, AbortSignal.any([signal, stop.signal]), async (device, session) => {
    attached.resolve(device)
    await once(session, 'abort')
  }, (sdp, signal) => answerPeer(sdp, signal, mode, mode === 'ptt' ? { address: '127.0.0.1' } : {}))
  t.after(async () => { stop.abort(); await listening })
  const [socket] = await once(hub, 'connection')
  await once(socket, 'message')
  socket.send(JSON.stringify({
    type: 'offer', sessionId: 's1', deviceId: 'test', sdp: mode === 'ptt'
      ? client.localDescription!.sdp.replaceAll('a=setup:actpass', 'a=setup:active')
      : client.localDescription!.sdp,
  }))
  const [reply] = await once(socket, 'message')
  const { type, sdp } = JSON.parse(reply.toString())
  assert.equal(type, 'answer')
  const device = await attached.promise
  sender = new OpusRtpAudioSender(track, { encoder, payloadType: opusPayloadTypeFromSdp(sdp) })
  t.after(async () => {
    await device.close()
  })
  await client.setRemoteDescription({ type: 'answer', sdp })
  await Promise.all([device.connect(signal), ready.promise, silence.promise])
  const controller = new ConversationSessionController(device, undefined)
  const request = async (action: 'start' | 'stop') => {
    const type = 'conversation.' + action
    const response = new Deferred<boolean>()
    responses.set(action, response)
    dc.send(JSON.stringify({
      label: 'rtvi-ai', type: 'client-message', id: action,
      data: { t: 'stackchan.' + type, d: {
        schema: 'stackchan.event.v1', type, source: 'headTouch', requestId: action,
        gesture: action === 'start' ? 'forwardSwipe' : 'backwardSwipe',
      } },
    }))
    assert.equal(await response.promise, true)
    assert.equal(controller.desired, action === 'start')
  }
  await request('start')
  await speech.promise
  speech = new Deferred<void>()
  const tone = pcmChunk(encodePcm16Le(Int16Array.from({ length: 4800 },
    (_, index) => Math.round(9000 * Math.sin(index / 10)))), 48000)
  const uplink = (async () => {
    for await (const chunk of device.microphone(signal)) {
      assert.equal(chunk.sampleRate, 16000)
      if (audible(chunk.data)) return
    }
    assert.fail('no decoded uplink tone')
  })()
  const press = (type: string) => dc.send(JSON.stringify({
    label: 'rtvi-ai', type: 'ui-event', id: type,
    data: {
      event: 'stackchan.' + type,
      payload: { schema: 'stackchan.event.v1', source: 'button', type, turnId: 'ptt-0123abcd-1' },
    },
  }))
  if (mode === 'ptt') press('ptt.start')
  sender.start()
  sender.push(tone)
  if (mode === 'ptt') {
    await delay(100, signal)
    press('ptt.finish')
  }
  async function* playback() { yield tone }
  await Promise.all([uplink, device.playAudio(playback(), signal), speech.promise])
  await request('stop')
  await controller.close()
})
