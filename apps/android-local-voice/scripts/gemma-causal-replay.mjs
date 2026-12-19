import { createHash } from 'node:crypto'
import { appendFile, readFile, writeFile } from 'node:fs/promises'
import { resolve } from 'node:path'
import { fileURLToPath } from 'node:url'
import { setTimeout as delay } from 'node:timers/promises'
import { parseArgs } from 'node:util'

const RATE = 16_000
const BYTES_PER_MS = RATE * 2 / 1_000
const MAX_PCM = 30_000 * BYTES_PER_MS
const fixtures = ['literal', 'digits', 'name', 'correction', 'time', 'color', 'add', 'negation']
const sha256 = value => createHash('sha256').update(value).digest('hex')

export function readCanonicalWav(wav) {
  if (wav.length < 46 || wav.toString('ascii', 0, 4) !== 'RIFF' ||
      wav.toString('ascii', 8, 16) !== 'WAVEfmt ' ||
      wav.readUInt32LE(4) !== wav.length - 8 ||
      wav.readUInt32LE(16) !== 16 || wav.readUInt16LE(20) !== 1 ||
      wav.readUInt16LE(22) !== 1 || wav.readUInt32LE(24) !== RATE ||
      wav.readUInt32LE(28) !== RATE * 2 || wav.readUInt16LE(32) !== 2 ||
      wav.readUInt16LE(34) !== 16 || wav.toString('ascii', 36, 40) !== 'data' ||
      wav.readUInt32LE(40) !== wav.length - 44 || wav.length % 2 !== 0 ||
      wav.length - 44 > MAX_PCM) throw new Error('Expected canonical 16 kHz mono PCM16 WAV, at most 30 seconds')
  return wav.subarray(44)
}

export async function sendPttTurn({ pcm, mode, chunkMs, send, now = () => performance.now(), sleep = delay }) {
  if (!['batch', 'incremental'].includes(mode) || !Number.isSafeInteger(chunkMs) || chunkMs < 20 || chunkMs > 1000 ||
      pcm.length < 2 || pcm.length % 2 || pcm.length > MAX_PCM) throw new Error('Invalid PTT replay')
  const n = chunkMs * BYTES_PER_MS
  const start = now()
  const targetRelease = start + pcm.length / BYTES_PER_MS
  const append = bytes => send({ type: 'input_audio_buffer.append', audio: bytes.toString('base64') })
  let bytesBeforeRelease = 0
  let appendsBeforeRelease = 0
  let appendCount = 0
  let firstAppendMs
  const until = async target => {
    const remaining = target - now()
    if (remaining > 0) await sleep(Math.ceil(remaining))
  }
  // In the paced arm, a chunk only becomes available after its last sample.
  if (mode === 'incremental') {
    for (; bytesBeforeRelease + n < pcm.length;) {
      const end = bytesBeforeRelease + n
      await until(start + end / BYTES_PER_MS)
      if (now() >= targetRelease) break
      firstAppendMs ??= now()
      append(pcm.subarray(bytesBeforeRelease, end))
      bytesBeforeRelease = end
      appendsBeforeRelease++
      appendCount++
    }
  }
  await until(targetRelease)
  const releaseMs = now()
  firstAppendMs ??= releaseMs
  append(pcm.subarray(bytesBeforeRelease))
  appendCount++
  send({ type: 'input_audio_buffer.commit' })
  send({ type: 'response.create', response: { output_modalities: ['text'], max_output_tokens: 32 } })
  return { releaseMs, firstAppendBeforeReleaseMs: releaseMs - firstAppendMs,
    bytesBeforeRelease, appendsBeforeRelease, appendCount, inputBytes: pcm.length }
}

async function measure(endpoint, pcm, mode, chunkMs) {
  const key = process.env.DOCK_GEMMA_REPLAY_KEY
  const socket = new WebSocket(endpoint, key ? { headers: { Authorization: 'Bearer ' + key } } : undefined)
  const events = []
  let wake
  let failure
  const deadline = AbortSignal.timeout(120_000)
  function notify() { wake?.() }
  socket.addEventListener('message', ({ data }) => {
    try {
      const event = JSON.parse(data)
      if (event.type === 'error') throw new Error(event.error?.message ?? 'Realtime server error')
      events.push({ ...event, at: performance.now() })
    } catch (error) { failure = error }
    notify()
  })
  socket.addEventListener('close', () => { failure ??= new Error('Realtime socket closed'); notify() })
  socket.addEventListener('error', () => { failure ??= new Error('Realtime socket failed'); notify() })
  deadline.addEventListener('abort', () => { failure ??= new Error('Realtime trial timed out'); notify() })
  const receive = async type => {
    while (true) {
      if (failure) throw failure
      const event = events.find(e => e.type === type)
      if (event) return event
      await new Promise(r => { wake = r })
    }
  }
  const send = event => {
    if (failure) throw failure
    socket.send(JSON.stringify(event))
  }
  try {
    await receive('session.created')
    send({ type: 'session.update', session: {
      type: 'realtime',
      instructions: '音声の指示に従ってください。短い日本語で、答えだけを返してください。推論や説明は出力しないでください。',
      output_modalities: ['text'],
      max_output_tokens: 32,
      audio: { input: { format: { type: 'audio/pcm', rate: RATE }, turn_detection: null } },
    } })
    await receive('session.updated')
    const replay = await sendPttTurn({ pcm, mode, chunkMs, send, sleep: ms => delay(ms, undefined, { signal: deadline }) })
    const end = await receive('response.done')
    const committed = events.filter(e => e.type === 'input_audio_buffer.committed')
    const opened = events.filter(e => e.type === 'response.created')
    if (end.response?.status !== 'completed' || committed.length !== 1 || opened.length !== 1 ||
        committed[0].at < replay.releaseMs || opened[0].at < committed[0].at) {
      throw new Error('Expected exactly one committed input and one completed response after PTT release')
    }
    const deltas = events.filter(e => e.type === 'response.output_text.delta')
    let answer = ''
    let sentenceAt
    for (const e of deltas) {
      answer += e.delta
      if (sentenceAt == null && /[^\s。！？!?][。！？!?\n]/u.test(answer)) sentenceAt = e.at
    }
    const full = events.find(e => e.type === 'response.output_text.done')
    if (!answer.trim() || !deltas.length || deltas[0].at < replay.releaseMs || full?.text !== answer) {
      throw new Error('Missing or inconsistent text response')
    }
    return {
      mode, inputBytes: replay.inputBytes, inputSha256: sha256(pcm),
      inputMs: pcm.length / BYTES_PER_MS, firstAppendBeforeReleaseMs: replay.firstAppendBeforeReleaseMs,
      appendsBeforeRelease: replay.appendsBeforeRelease, appendCount: replay.appendCount,
      bytesBeforeRelease: replay.bytesBeforeRelease, committed: committed.length, responses: opened.length,
      releaseToCommitAckMs: committed[0].at - replay.releaseMs,
      releaseToFirstTextMs: deltas[0].at - replay.releaseMs,
      releaseToSpeakableTextMs: (sentenceAt ?? full.at) - replay.releaseMs,
      releaseToDoneMs: end.at - replay.releaseMs, answer,
    }
  } finally {
    socket.close()
  }
}

async function main() {
  const { values } = parseArgs({ options: {
    fixtures: { type: 'string' },
    port: { type: 'string', default: '35851' },
    id: { type: 'string', multiple: true },
    'chunk-ms': { type: 'string', default: '240' },
    reverse: { type: 'boolean' },
    out: { type: 'string' },
  } })
  const port = Number(values.port), chunkMs = Number(values['chunk-ms'])
  if (!values.fixtures || !Number.isSafeInteger(port) || port < 1024 || port > 65535 ||
      !Number.isSafeInteger(chunkMs) || chunkMs < 20 || chunkMs > 1000) {
    throw new Error('Use --fixtures <canonical WAV directory> [--port 35851] [--id correction] [--chunk-ms 240]')
  }
  const endpoint = 'ws://127.0.0.1:' + port + '/v1/realtime'
  const ids = values.id ?? fixtures
  if (!ids.every(id => /^[a-z0-9][a-z0-9-]{0,31}$/.test(id))) throw new Error('Unknown synthetic fixture ID')
  if (values.out) await writeFile(values.out, '', { flag: 'wx' })
  for (const [index, id] of ids.entries()) {
    const pcm = readCanonicalWav(await readFile(resolve(values.fixtures, id + '.wav')))
    const incrementalFirst = (index % 2 === 1) !== Boolean(values.reverse)
    const modes = incrementalFirst ? ['incremental', 'batch'] : ['batch', 'incremental']
    for (const mode of modes) {
      const row = await measure(endpoint, pcm, mode, chunkMs)
      const json = JSON.stringify({ id, chunkMs, ...row })
      if (values.out) await appendFile(values.out, json + '\n')
      else console.log(json)
      await delay(200)
    }
  }
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  await main()
}
