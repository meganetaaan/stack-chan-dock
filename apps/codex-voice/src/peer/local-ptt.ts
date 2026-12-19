import { trimIrodoriEnd } from '../audio/trim-irodori.js'
import { gemmaInput } from '../conversation/gemma.js'
import { haruka, localRecognition, localReply, runLocalConversation } from '../conversation/local.js'
import { configuredIrodori } from '../audio/irodori.js'
import { PeerDevice } from './device.js'
import { randomBytes } from 'node:crypto'
import { once } from 'node:events'
import { readFileSync } from 'node:fs'
import { isIPv4 } from 'node:net'

import { createLanHub } from './lan-hub.js'
import { listenForPeer } from './hub.js'
import { answerPeer } from './rtc.js'

const [address, keyFile, asrDir, mode, ...extra] = process.argv.slice(2)
if (!address || !isIPv4(address) || !/^(192\.168\.|10\.|172\.(1[6-9]|2\d|3[01])\.|127\.0\.0\.1$)/.test(address)
    || !keyFile || !asrDir || extra.length || (mode !== undefined && mode !== '--conversation' && mode !== '--gemma')) {
  throw new Error('local-ptt <LAN IPv4> <device token file> (<ASR directory> [--conversation] | <Gemma key file> --gemma)')
}
const direct = mode === '--gemma'
const converse = direct || mode === '--conversation'
const speech = converse ? configuredIrodori() : undefined
const key = direct ? readFileSync(asrDir, 'utf8').trim() : ''
if (direct && (!key || !speech)) throw new Error('Direct mode requires a local Gemma key and Irodori')
const recognize = localRecognition(asrDir)
const token = randomBytes(32).toString('hex')
const deviceId = 'stackchan'
const hub = createLanHub(deviceId, readFileSync(keyFile, 'utf8').trim(), token)
const stop = new AbortController()
function log(event: string) {
  console.log(new Date().toISOString(), event)
}
function shutdown() {
  stop.abort()
  hub.close()
}
process.once('SIGINT', shutdown)
process.once('SIGTERM', shutdown)
hub.control.listen(0, '127.0.0.1')
await once(hub.control, 'listening')
const control = hub.control.address()
if (!control || typeof control === 'string') throw new Error('No control port')
hub.signaling.on('request', () => log('offer request'))
hub.signaling.listen(8787, address)
await once(hub.signaling, 'listening')
log('Hub ready ' + address)
try {
  await listenForPeer({
    url: 'ws://127.0.0.1:' + control.port + '/dock', token, deviceId, mode: 'ptt',
  }, stop.signal, async (device, signal) => {
    await device.connect(signal)
    if (converse) {
      if (!(device instanceof PeerDevice)) throw new Error('Expected a WebRTC device')
      if (direct && speech) return runLocalConversation(device, signal, {
        openInput: attempt => gemmaInput(key, attempt, log), speak: trimIrodoriEnd(speech),
      }, log)
      return runLocalConversation(device, signal, { recognize, reply: localReply, speak: speech ?? haruka }, log)
    }
    log('PTT ready')
    await device.closed
    log('peer closed')
  }, async (offer, signal, mode) => {
    log('offer ' + offer.split(/\r?\n/).filter(line => /^(m=|a=rtpmap:|a=setup:)/.test(line)).join(' '))
    let running = false
    try {
      return await answerPeer(offer, signal, mode, {
        address, mediaTimeoutMs: 12000, diagnostic: log,
        ...(!converse && { onTurn(pcm: Uint8Array, id: string) {
          if (running || signal.aborted) return log('ASR busy or disconnected')
          log('commit ' + id + ' ' + pcm.byteLength / 32 + ' ms')
          running = true
          void recognize(pcm, signal)
            .then(text => { if (!signal.aborted) log('ASR ' + id + ' ' + text) })
            .catch(() => log('ASR failed'))
            .finally(() => { running = false })
        } }),
      })
    } catch (error) {
      log(error instanceof Error ? error.message : 'SDP failure')
      throw error
    }
  })
} finally {
  hub.close()
}
