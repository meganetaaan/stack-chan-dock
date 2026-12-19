import { dockSocketUrl, lanSdp } from './provider.js'
import { retryDisposition } from '../retry-policy.js'
import WebSocket from 'ws'
import { setTimeout as sleep } from 'node:timers/promises'
import type { StackChanDevice } from '../types.js'
import { answerPeer } from './rtc.js'

type Registration = {
  url: string
  provider?: { address: string, log(message: string): void }
  token: string
  deviceId: string
  mode: 'ptt' | 'auto'
}

type Answer = (offer: string, signal: AbortSignal, mode: Registration['mode']) =>
  Promise<{ sdp: string, device: StackChanDevice }>

export async function listenForPeer(
  config: Registration,
  signal: AbortSignal,
  run: (device: StackChanDevice, signal: AbortSignal) => Promise<void>,
  answer: Answer = answerPeer,
): Promise<void> {
  const url = new URL(config.url)
  const provider = config.provider
  if (provider) {
    if (url.protocol !== 'https:' || url.pathname !== '/' || url.search || url.hash) {
      throw new Error('Expected an HTTPS Hub origin')
    }
  } else if (url.protocol !== 'wss:' && !(url.protocol === 'ws:' && url.hostname === '127.0.0.1')) {
    throw new Error('Dock Hub requires wss or loopback ws')
  }
  if (!config.deviceId || !config.token || url.username || url.password) {
    throw new Error('Dock Hub requires a device ID and bearer token')
  }
  while (!signal.aborted) {
    let target = url
    if (provider) {
      try {
        target = await dockSocketUrl(url, config.token, signal)
      } catch {
        if (signal.aborted) return
        provider.log('Hub ticket unavailable, retrying')
        await sleep(5000, undefined, { signal }).catch(() => {})
        continue
      }
      if (signal.aborted) return
    }
    const socket = new WebSocket(target, {
      ...(provider ? {} : { headers: { Authorization: 'Bearer ' + config.token } }),
      maxPayload: 128 * 1024,
      handshakeTimeout: 10000,
      perMessageDeflate: false,
    })
    const stop = () => socket.terminate()
    signal.addEventListener('abort', stop, { once: true })
    const send = (message: object) => {
      if (socket.readyState === WebSocket.OPEN) socket.send(JSON.stringify(message))
    }
    let fatal: { error: unknown } | undefined
    let active: { id: string, controller: AbortController, done: Promise<void> } | undefined
    let registered = !provider
    let heartbeat: NodeJS.Timeout | undefined
    let deadline: NodeJS.Timeout | undefined
    socket.on('open', () => {
      send({ type: 'register', deviceId: config.deviceId,
        ...(provider && { capabilities: ['webrtc.ptt.v1'], maxConcurrency: 1 }) })
      if (provider) deadline = setTimeout(stop, 10000)
    })
    socket.on('error', stop)
    socket.on('message', (bytes, binary) => {
      if (binary) return
      let message
      try { message = JSON.parse(bytes.toString()) } catch { return }
      if (provider && registered && message?.type === 'pong') {
        deadline?.refresh()
        return
      }
      if (message?.deviceId !== config.deviceId) return
      const { sessionId, type, sdp } = message
      if (!registered && provider) {
        if (type !== 'registered') return stop()
        registered = true
        clearTimeout(deadline)
        deadline = setTimeout(stop, 35000)
        heartbeat = setInterval(() => send({ type: 'ping' }), 10000)
        provider.log('Hub registered webrtc.ptt.v1')
        return
      }
      if (typeof sessionId !== 'string' || !/^[\w.-]{1,128}$/.test(sessionId)) return
      if (type === 'end' && active?.id === sessionId) {
        provider?.log('Hub session ended')
        active.controller.abort()
        return
      }
      if (type !== 'offer' || typeof sdp !== 'string' || !sdp.startsWith('v=0')) return
      const route = { deviceId: config.deviceId, sessionId }
      if (active) {
        if (active.id !== sessionId) send({ ...route, type: 'busy' })
        return
      }
      const controller = new AbortController()
      const done = (async () => {
        let device: StackChanDevice | undefined
        const timer = setTimeout(() => {
          if (!device?.connected) controller.abort()
        }, 30000)
        try {
          provider?.log('Hub offer')
          const response = await answer(provider ? lanSdp(sdp) : sdp, controller.signal, config.mode)
          device = response.device
          if (controller.signal.aborted) return
          send({ ...route, type: 'answer', sdp: provider ? lanSdp(response.sdp, provider.address) : response.sdp })
          provider?.log('Hub answer sent')
          void device.closed.then(() => controller.abort(), () => controller.abort())
          try {
            await run(device, controller.signal)
          } catch (error) {
            if (retryDisposition(error) !== 'stop') throw error
            fatal = { error }
            socket.terminate()
          }
        } finally {
          clearTimeout(timer)
          controller.abort()
          await device?.close()
        }
      })().catch(() => console.warn('Dock peer session failed')).finally(() => {
        active = undefined
        send({ ...route, type: 'end' })
      })
      active = { id: sessionId, controller, done }
    })
    await new Promise<void>(resolve => socket.once('close', () => resolve()))
    clearInterval(heartbeat)
    clearTimeout(deadline)
    provider?.log('Hub disconnected')
    signal.removeEventListener('abort', stop)
    active?.controller.abort()
    await active?.done
    if (fatal) throw fatal.error
    if (!signal.aborted) await sleep(1000, undefined, { signal }).catch(() => {})
  }
}
