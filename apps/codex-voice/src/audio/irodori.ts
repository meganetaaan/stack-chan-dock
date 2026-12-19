import { readFileSync } from 'node:fs'
import type { PcmChunk } from '../types.js'

export type AssistantSpeech = (text: string, signal: AbortSignal) => AsyncIterable<PcmChunk>

export function configuredIrodori(
  env: NodeJS.ProcessEnv = process.env,
  inactivityMs = 20_000,
): AssistantSpeech | undefined {
  const raw = env.STACKCHAN_IRODORI_URL
  if (!raw) return undefined
  const url = new URL(raw)
  if (!['127.0.0.1', '[::1]'].includes(url.hostname) ||
    !['http:', 'https:'].includes(url.protocol) ||
    url.username || url.password || url.search || url.hash || url.pathname !== '/') {
    throw new Error('STACKCHAN_IRODORI_URL must be an HTTP(S) loopback origin without a path')
  }
  const tokenFile = env.STACKCHAN_IRODORI_TOKEN_FILE
  const token = tokenFile ? readFileSync(tokenFile, 'utf8').trim() : undefined
  if (tokenFile && (!token || /[^!-~]/.test(token))) throw new Error('Invalid Irodori token file')
  const speechUrl = new URL('/v1/audio/speech', url)
  return async function* (text, signal) {
    const stall = new AbortController()
    const transportSignal = AbortSignal.any([signal, stall.signal])
    async function awaitTransport<T>(operation: () => Promise<T>): Promise<T> {
      const timer = setTimeout(() => stall.abort(new Error('Irodori transport stalled')), inactivityMs)
      try {
        return await operation()
      } finally {
        clearTimeout(timer)
      }
    }
    const response = await awaitTransport(() => fetch(speechUrl, {
      method: 'POST',
      redirect: 'error',
      headers: { 'Content-Type': 'application/json', ...(token ? { Authorization: 'Bearer ' + token } : {}) },
      body: JSON.stringify({
        model: 'irodori-tts-v5-pdd2', input: text, voice: 'dock',
        seed: 38, response_format: 'pcm', sample_rate: 24_000,
      }),
      signal: transportSignal,
    }))
    if (!response.ok || !response.body || response.headers.get('x-sample-rate') !== '24000' ||
      response.headers.get('content-type')?.split(';')[0] !== 'audio/pcm') {
      await response.body?.cancel()
      throw new Error('Irodori returned no valid 24 kHz PCM (HTTP ' + response.status + ')')
    }
    const reader = response.body.getReader()
    let tail = Buffer.alloc(0)
    let received = false
    try {
      while (true) {
        const { done, value } = await awaitTransport(() => reader.read())
        if (done) break
        const bytes = Buffer.concat([tail, value])
        const even = bytes.length - bytes.length % 2
        tail = bytes.subarray(even)
        for (let i = 0; i < even; i += 4096) {
          signal.throwIfAborted()
          received = true
          yield { data: bytes.subarray(i, Math.min(i + 4096, even)), sampleRate: 24_000, channels: 1, format: 's16le' }
        }
      }
      if (!received || tail.length) throw new Error('Irodori returned empty or truncated PCM')
    } finally {
      await reader.cancel().catch(() => undefined)
      reader.releaseLock()
    }
  }
}
