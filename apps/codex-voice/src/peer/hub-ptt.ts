import { readFileSync } from 'node:fs'
import { once } from 'node:events'
import { configuredIrodori } from '../audio/irodori.js'
import { trimIrodoriEnd } from '../audio/trim-irodori.js'
import { gemmaInput } from '../conversation/gemma.js'
import { runLocalConversation } from '../conversation/local.js'
import { PeerDevice } from './device.js'
import { listenForPeer } from './hub.js'
import { privateAddress } from './provider.js'
import { answerPeer } from './rtc.js'

const [url, deviceId, credentialFile, gemmaFile, address, ...extra] = process.argv.slice(2)
if (!url || !deviceId || !credentialFile || !gemmaFile || !address || !privateAddress(address) || extra.length) {
  throw new Error('hub-ptt <HTTPS origin> <device ID> <provider credential file> <Gemma key file> <Dock LAN IPv4>')
}
if (process.env.NODE_TLS_REJECT_UNAUTHORIZED === '0') throw new Error('Hub requires TLS verification')
const stop = new AbortController()
if (process.send) process.once('disconnect', () => stop.abort())
async function assignedCredential(): Promise<string> {
  if (!process.connected) throw new Error('Expected PC Dock supervisor')
  const [message] = await once(process, 'message', { signal: stop.signal })
  if (typeof message?.credential !== 'string') throw new Error('Missing assignment credential')
  return message.credential
}
const token = credentialFile === '--ipc' ? await assignedCredential() : readFileSync(credentialFile, 'utf8').trim()
const key = readFileSync(gemmaFile, 'utf8').trim()
const speech = configuredIrodori()
if (!token || !key || token === key || !speech) throw new Error('Use distinct credentials and configure Irodori')
const speak = trimIrodoriEnd(speech)
process.once('SIGINT', () => stop.abort())
process.once('SIGTERM', () => stop.abort())
function log(event: string) {
  if (process.connected && ['Hub registered webrtc.ptt.v1', 'Hub disconnected', 'PTT ready', 'PTT standby', 'Hub session ended', 'peer closed', 'peer failed'].includes(event)) {
    process.send?.(event)
  }
  console.log(new Date().toISOString(), event)
}

await listenForPeer({
  url, deviceId, token, mode: 'ptt', provider: { address, log },
}, stop.signal, async (device, signal) => {
  if (!(device instanceof PeerDevice)) throw new Error('Expected WebRTC device')
  await device.connect(signal)
  try {
    await runLocalConversation(device, signal, {
      openInput: attempt => gemmaInput(key, attempt, log), speak,
    }, log)
  } finally {
    log('peer closed')
  }
}, (offer, signal, mode) => answerPeer(offer, signal, mode, {
  address, mediaTimeoutMs: 12000, diagnostic: log,
}))
