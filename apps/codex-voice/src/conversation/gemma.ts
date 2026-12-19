import WebSocket from 'ws'
import { Deferred } from '../async.js'

const chunkBytes = 240 * 32
export interface DirectInput {
  append(pcm: Uint8Array): void
  commit(): Promise<string>
  cancel(): void
}

export function gemmaInput(key: string, signal: AbortSignal, log: (event: string) => void,
                           port = 35851): DirectInput {
  signal.throwIfAborted()
  const ws = new WebSocket('ws://127.0.0.1:' + port + '/v1/realtime', {
    headers: { Authorization: 'Bearer ' + key }, maxPayload: 1024 * 1024,
    handshakeTimeout: 5000, perMessageDeflate: false,
  })
  const result = new Deferred<string>()
  // Connection errors can arrive before the user releases the button.
  void result.promise.catch(() => {})
  let phase: 'opening' | 'configuring' | 'ready' | 'sent' | 'committed' | 'responding' | 'closed' = 'opening'
  let buffer = Buffer.alloc(0)
  let finished = false
  let sentBytes = 0
  let answer = ''
  let timeout = setTimeout(() => close('Gemma recording timeout'), 121000)
  const cancel = () => close('Cancelled')
  signal.addEventListener('abort', cancel, { once: true })

  function close(error?: string) {
    if (phase === 'closed') return
    phase = 'closed'
    clearTimeout(timeout)
    signal.removeEventListener('abort', cancel)
    if (error) result.reject(new Error(error))
    else result.resolve(answer.trim())
    buffer = Buffer.alloc(0)
    if (ws.readyState === WebSocket.OPEN) ws.close()
    else if (ws.readyState === WebSocket.CONNECTING) ws.terminate()
  }
  const send = (value: object) => ws.send(JSON.stringify(value))
  function flush() {
    if (phase !== 'ready' || ws.readyState !== WebSocket.OPEN) return
    while (buffer.length >= chunkBytes || (finished && buffer.length)) {
      const chunk = buffer.subarray(0, chunkBytes)
      send({ type: 'input_audio_buffer.append', audio: chunk.toString('base64') })
      if (!sentBytes) log('first PCM to Gemma')
      sentBytes += chunk.length
      buffer = buffer.subarray(chunk.length)
    }
    if (!finished) return
    phase = 'sent'
    send({ type: 'input_audio_buffer.commit' })
    send({ type: 'response.create', response: { output_modalities: ['text'], max_output_tokens: 64 } })
  }
  ws.on('error', () => close('Gemma socket failed'))
  ws.on('close', () => close('Gemma disconnected'))
  ws.on('message', data => {
    if (phase === 'closed') return
    try {
      const event = JSON.parse(data.toString())
      switch (event.type) {
        case 'session.created':
          if (phase !== 'opening') return close('Duplicate session')
          phase = 'configuring'
          send({ type: 'session.update', session: {
            type: 'realtime', output_modalities: ['text'], max_output_tokens: 64,
            instructions: 'あなたは卓上ロボットのスタックチャンです。音声の質問に日本語で短く自然に一文で答えてください。文字起こしや推論、記号は不要です。',
            audio: { input: { format: { type: 'audio/pcm', rate: 16000 }, turn_detection: null } },
          } })
          break
        case 'session.updated':
          if (phase !== 'configuring') return close('Unexpected session update')
          phase = 'ready'
          flush()
          break
        case 'input_audio_buffer.committed':
          if (phase !== 'sent') return close('Unexpected commit')
          phase = 'committed'
          break
        case 'response.created':
          if (phase !== 'committed') return close('Unexpected response')
          phase = 'responding'
          break
        case 'response.output_text.delta':
          if (phase !== 'responding' || typeof event.delta !== 'string') return close('Invalid delta')
          if (!answer && event.delta) log('first text')
          answer += event.delta
          if (answer.length > 512) close('Gemma response too long')
          break
        case 'response.done':
          if (phase !== 'responding' || !answer.trim() || event.response?.status !== 'completed') {
            return close('Incomplete Gemma response')
          }
          close()
          break
        case 'error':
          close('Gemma rejected request')
      }
    } catch { close('Invalid Gemma message') }
  })
  return {
    append(pcm) {
      if (finished || phase === 'closed') return
      buffer = Buffer.concat([buffer, pcm])
      flush()
    },
    commit() {
      if (!finished && phase !== 'closed') {
        clearTimeout(timeout)
        timeout = setTimeout(() => close('Gemma response timeout'), 90000)
        log('Gemma bytes before commit ' + sentBytes)
        finished = true
        flush()
      }
      return result.promise
    },
    cancel,
  }
}
