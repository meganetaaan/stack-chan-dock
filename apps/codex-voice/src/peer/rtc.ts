import { MediaStreamTrack, RTCPeerConnection, useOPUS, type RTCDataChannel } from 'werift'
import { Deferred } from '../async.js'
import { pcmChunk, resamplePcmChunks, StreamingPcm16Resampler } from '../audio/pcm.js'
import {
  createWebRtcOpusEncoder, opusPayloadTypeFromSdp, OpusRtpAudioDecoder,
  OpusRtpAudioReceiver, OpusRtpAudioSender, WEBRTC_AUDIO_FRAME_SAMPLES,
} from '../audio/webrtc.js'
import { PeerDevice } from './device.js'

type PeerOptions = {
  address?: string
  mediaTimeoutMs?: number
  onTurn?(pcm: Uint8Array, id: string): void
  diagnostic?(event: string): void
}

export async function answerPeer(
  offer: string, signal: AbortSignal, mode: 'ptt' | 'auto' = 'ptt', options: PeerOptions = {},
) {
  signal.throwIfAborted()
  const sections = offer.split(/^m=/m).slice(1)
  const audio = sections.find(section => section.startsWith('audio '))
  if (sections.length !== 2 || !sections.some(section => section.startsWith('application ')) ||
      !audio || !/^a=rtpmap:\d+ opus\/48000\/2\s*$/im.test(audio) ||
      /^a=(inactive|sendonly|recvonly)\s*$/im.test(audio)) {
    throw new Error('Expected one bidirectional Opus track and one data channel transport')
  }

  const payloadType = opusPayloadTypeFromSdp(audio)
  const encoder = await createWebRtcOpusEncoder()
  const decoder = await OpusRtpAudioDecoder.create().catch(error => {
    encoder.free()
    throw error
  })
  const peer = new RTCPeerConnection({
    iceServers: [], bundlePolicy: 'max-bundle',
    ...(options.address ? {
      iceInterfaceAddresses: { udp4: options.address }, iceUseIpv6: false,
      iceAdditionalHostAddresses: [options.address],
    } : {}),
    codecs: { audio: [useOPUS({ channels: 2 })] },
  })
  const track = new MediaStreamTrack({ kind: 'audio' })
  let channel: RTCDataChannel | undefined
  let sent: Deferred<void> | undefined
  let closed = false
  const disconnect = () => { void device.close() }
  let watchdog: NodeJS.Timeout | undefined
  const sender = new OpusRtpAudioSender({
    writeRtp(packet) {
      track.writeRtp(packet)
      sent?.resolve()
      sent = undefined
    },
  }, { encoder, payloadType, onError: disconnect })
  const resampler = new StreamingPcm16Resampler(48000, 16000)
  let received = false
  const receiver = new OpusRtpAudioReceiver({
    decoder, payloadType, onError: disconnect,
    onAudio(chunk, timing) {
      // Synthesized gap fill cannot count toward post-release silence.
      if (timing.source === 'packet' || timing.source === 'fec') {
        if (!received) options.diagnostic?.('decoded Opus')
        received = true
        device.receivePcm(pcmChunk(resampler.processBytes(chunk.data), 16000))
      }
    },
  })
  const device: PeerDevice = new PeerDevice({
    mode,
    ...(options.onTurn ? { onTurn: options.onTurn } : {}),
    send(json) {
      if (options.diagnostic) {
        const message = JSON.parse(json)
        options.diagnostic(message.data?.status ?? message.type)
      }
      if (channel?.readyState !== 'open') return disconnect()
      try { channel.send(json) } catch { disconnect() }
    },
    async play(source, abort) {
      const frameBytes = WEBRTC_AUDIO_FRAME_SAMPLES * 2
      const sendFrame = async (frame: Uint8Array) => {
        abort.throwIfAborted()
        if (closed || sent) throw new Error('WebRTC speaker unavailable')
        sender.push(pcmChunk(frame, 48000))
        sent = new Deferred<void>()
        const cancel = () => {
          sender.reset()
          sent?.reject(abort.reason)
          sent = undefined
        }
        abort.addEventListener('abort', cancel, { once: true })
        try { await sent.promise } finally { abort.removeEventListener('abort', cancel) }
      }
      let pending = Buffer.alloc(0)
      for await (const chunk of resamplePcmChunks(source, 48000)) {
        pending = Buffer.concat([pending, chunk.data])
        while (pending.length >= frameBytes) {
          await sendFrame(pending.subarray(0, frameBytes))
          pending = pending.subarray(frameBytes)
        }
      }
      if (pending.length) await sendFrame(Buffer.concat([pending], frameBytes))
    },
    async close() {
      if (closed) return
      closed = true
      clearTimeout(watchdog)
      signal.removeEventListener('abort', disconnect)
      sent?.reject(new Error('WebRTC disconnected'))
      sender.stop()
      receiver.stop()
      decoder.close()
      encoder.free()
      track.stop()
      await peer.close()
    },
  })
  try {
    signal.throwIfAborted()
    signal.addEventListener('abort', disconnect, { once: true })
    peer.connectionStateChange.subscribe(state => {
      if (closed) return
      options.diagnostic?.('peer ' + state)
      if (state === 'connected') {
        sender.start()
        if (options.mediaTimeoutMs && !watchdog) {
          watchdog = setTimeout(disconnect, options.mediaTimeoutMs)
        }
      }
      if (['failed', 'closed', 'disconnected'].includes(state)) disconnect()
    })
    peer.onDataChannel.subscribe(dc => {
      if (channel || !dc.ordered || dc.maxRetransmits !== null || dc.maxPacketLifeTime !== null) {
        disconnect()
        return
      }
      channel = dc
      dc.stateChange.subscribe(state => { if (state === 'closed' && !closed) disconnect() })
      dc.error.subscribe(disconnect)
      dc.onMessage.subscribe(json => {
        if (closed || typeof json !== 'string') return
        const accepted = device.receiveControl(json)
        if (options.diagnostic) {
          if (!accepted) return options.diagnostic('control rejected')
          const message = JSON.parse(json)
          options.diagnostic(message.data?.event ?? message.type)
        }
      })
    })
    let attached = false
    peer.onTrack.subscribe(remote => {
      if (attached || remote.kind !== 'audio') return disconnect()
      attached = true
      remote.onReceiveRtp.subscribe(packet => {
        if (closed) return
        watchdog?.refresh()
        receiver.push(packet)
      })
    })
    peer.addTrack(track)
    await peer.setRemoteDescription({ type: 'offer', sdp: offer })
    if (options.address && peer.sctpTransport && /^a=setup:active\s*$/m.test(offer)) {
      // The CoreS3 takes the active DTLS role but waits for the Dock's SCTP INIT.
      // werift 0.24.1 would otherwise wait as the controlled ICE peer.
      Object.defineProperty(peer.sctpTransport, 'isServer', { value: false })
    }
    const answer = await peer.createAnswer()
    // werift 0.24.1 inserts a public STUN fallback even with iceServers: [].
    for (const ice of peer.iceTransports) Reflect.deleteProperty(ice.connection, 'stunServer')
    await peer.setLocalDescription(answer)
    signal.throwIfAborted()
    if (!peer.localDescription || closed) throw new Error('WebRTC answer unavailable')
    const sdp = options.address ? peer.localDescription.sdp.split('\r\n')
      .filter(line => !line.startsWith('a=candidate:') || line.split(' ')[4] === options.address)
      .join('\r\n') : peer.localDescription.sdp
    if (opusPayloadTypeFromSdp(sdp) !== payloadType) throw new Error('Unexpected Opus payload in answer')
    return { sdp, device }
  } catch (error) {
    await device.close()
    throw error
  }
}
