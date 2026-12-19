import { spawn } from 'node:child_process'
import { resolve } from 'node:path'
import { fileURLToPath } from 'node:url'
import { delay } from '../async.js'
import { pcmChunk } from '../audio/pcm.js'
import type { AssistantSpeech } from '../audio/irodori.js'
import type { PeerDevice } from '../peer/device.js'
import { ConversationSessionController } from './session-controller.js'

import type { DirectInput } from './gemma.js'

type Message = { role: 'user' | 'assistant', content: string }
type TextServices = {
  recognize(pcm: Uint8Array, signal: AbortSignal): Promise<string>
  reply(messages: Message[], signal: AbortSignal): Promise<string>
  speak: AssistantSpeech
}

export type TurnServices = TextServices | {
  openInput(signal: AbortSignal): DirectInput
  speak: AssistantSpeech
}

function pipe(program: string, args: string[], input: Uint8Array, signal: AbortSignal): Promise<Buffer> {
  signal.throwIfAborted()
  return new Promise((resolve, reject) => {
    const process = spawn(program, args, {
      windowsHide: true, signal, timeout: 60000, stdio: ['pipe', 'pipe', 'ignore'],
    })
    const chunks: Buffer[] = []
    process.stdout.on('data', bytes => chunks.push(bytes))
    process.stdin.on('error', reject)
    process.on('error', reject)
    process.once('close', code => {
      if (code === 0) resolve(Buffer.concat(chunks))
      else reject(new Error('Local speech process failed: ' + code))
    })
    process.stdin.end(input)
  })
}

export function localRecognition(dir: string): TextServices['recognize'] {
  return async (pcm, signal) => {
    const output = await pipe(resolve(dir, '.venv/Scripts/python.exe'), [resolve(dir, 'transcribe.py')], pcm, signal)
    return output.toString('utf8').trim()
  }
}

export const haruka: AssistantSpeech = async function* (text, signal) {
  const script = fileURLToPath(new URL('../../../scripts/haruka.ps1', import.meta.url))
  const pcm = await pipe('powershell.exe', ['-NoProfile', '-NonInteractive', '-File', script], Buffer.from(text), signal)
  if (!pcm.length || pcm.length % 2) throw new Error('Invalid TTS audio')
  yield pcmChunk(pcm, 24000)
}

export const localReply: TextServices['reply'] = async (messages, signal) => {
  const response = await fetch('http://127.0.0.1:18932/v1/chat/completions', {
    method: 'POST', signal: AbortSignal.any([signal, AbortSignal.timeout(60000)]),
    headers: { 'Content-Type': 'application/json' }, redirect: 'error',
    body: JSON.stringify({
      model: 'dock-qwen', temperature: 0.3, max_tokens: 128,
      messages: [{
        role: 'system',
        content: 'あなたは卓上ロボットのスタックチャンです。相手の質問に日本語で明るく簡潔に答えてください。返事は読み上げ用の自然な一文、60文字以内。記号や絵文字、マークダウンは使いません。',
      }, ...messages],
    }),
  })
  if (!response.ok) throw new Error('Local model HTTP ' + response.status)
  const body = await response.json()
  const text = body.choices?.[0]?.message?.content
  if (typeof text !== 'string' || !text.trim() || text.length > 512) throw new Error('Invalid local reply')
  return text.trim()
}

export async function runLocalConversation(
  device: PeerDevice, signal: AbortSignal, services: TurnServices, log: (event: string) => void,
) {
  const session = new ConversationSessionController(device)
  const history: Message[] = []
  try {
    await session.activate()
    await session.runWithAudio(state => ({
      async run(attempt) {
        await state('listening')
        log('PTT ready')
        await device.serveTurns(async (pcm, id, direct) => {
          const report = (event: string) => log(id + ' ' + event)
          try {
            report(direct ? 'direct commit' : 'commit ' + pcm.byteLength / 32 + ' ms')
            await state('recognizing')
            attempt.throwIfAborted()
            let reply: string
            let user: Message | undefined
            if ('openInput' in services) {
              if (!direct) throw new Error('Missing direct input')
              device.showTurnStatus(id, 'Thinking...')
              reply = await direct.commit()
            } else {
              device.showTurnStatus(id, 'Recognizing...')
              const text = await services.recognize(pcm, attempt)
              attempt.throwIfAborted()
              if (!text.trim()) return report('empty transcript')
              report('ASR ' + text)
              device.showTurnStatus(id, 'Thinking...')
              user = { role: 'user', content: text }
              reply = await services.reply([...history, user], attempt)
            }
            attempt.throwIfAborted()
            report('AI ' + reply)
            device.showTurnStatus(id, 'Speaking...')
            await state('speaking')
            let bytes = 0
            async function* audio() {
              for await (const chunk of services.speak(reply, attempt)) {
                attempt.throwIfAborted()
                if (!bytes) report('TTS ' + chunk.sampleRate + ' Hz')
                bytes += chunk.data.byteLength
                yield chunk
              }
            }
            await device.playAudio(audio(), attempt)
            attempt.throwIfAborted()
            if (!bytes) throw new Error('No speech generated')
            report('Opus sent ' + bytes / 48 + ' ms')
            if (user) history.push(user, { role: 'assistant', content: reply })
            if (history.length > 8) history.splice(0, 2)
            if (!('openInput' in services)) await delay(300, attempt)
          } catch (error) {
            if (!attempt.aborted) {
              report('error ' + (error instanceof Error ? error.message : 'turn failed'))
              device.showTurnStatus(id, 'Please retry')
              await delay(1200, attempt)
            }
          } finally {
            if (!attempt.aborted) {
              await state('listening')
              device.showTurnStatus(id, 'Hold to talk')
            }
          }
        }, attempt, 'openInput' in services ? () => services.openInput(attempt) : undefined)
          .finally(() => log('PTT standby'))
      },
    }), signal)
  } finally {
    await session.close()
  }
}
