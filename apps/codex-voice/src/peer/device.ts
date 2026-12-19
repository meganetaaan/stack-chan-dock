import type { DirectInput } from '../conversation/gemma.js'
import { randomUUID } from 'node:crypto'
import { AsyncQueue, Deferred, delay, throwIfAborted } from '../async.js'
import type {
  StackChanDevice, PcmChunk, DeviceCapabilities, ConversationState, TaskExecutionState,
} from '../types.js'
import {
  parseStackChanApplicationEvent, STACKCHAN_EVENT_SCHEMA, taskStatusEvent,
  type ConversationRequestEvent, type ConversationResultEvent,
} from '../usb/events.js'

type PeerOptions = {
  mode: 'auto' | 'ptt'
  send(json: string): void
  play: StackChanDevice['playAudio']
  close(): Promise<void>
  now?(): number
  onTurn?(pcm: Uint8Array, turnId: string): void
}

type Frame = { at: number; data: Buffer; voiced: boolean }
type Capture = {
  direct: DirectInput | undefined
  id: string
  start: number
  first: number | undefined
  frames: Buffer[]
  bytes: number
}
type Turn =
  | { phase: 'standby' }
  | ({ phase: 'recording' } & Capture)
  | ({ phase: 'draining'; finish: number; silence: number; timer: NodeJS.Timeout } & Capture)
  | { phase: 'finalizing'; id: string }

type Request = {
  name: string
  ids: Set<string>
  result?: ConversationResultEvent
  expires?: number
}

function record(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value)
}

function identifier(value: unknown): value is string {
  return typeof value === 'string' && /^[\x21-\x7e]{1,128}$/.test(value)
}

const bytesPerMs = 16 * 2

export class PeerDevice implements StackChanDevice {
  readonly #options: PeerOptions
  readonly #now: () => number
  readonly #ready = new Deferred<void>()
  readonly #closed = new Deferred<Error | undefined>()
  readonly closed = this.#closed.promise
  readonly #listeners = new Set<(event: ConversationRequestEvent) => void>()
  readonly #requests = new Map<string, Request>()
  #state: 'waiting' | 'ready' | 'closed' = 'waiting'
  #mic: AsyncQueue<PcmChunk> | undefined
  #prefix: string | undefined
  #maximum = 0
  #turn: Turn = { phase: 'standby' }
  #history: Frame[] = []
  #historyBytes = 0
  #discardUntil = 0
  #openInput: (() => DirectInput) | undefined
  #handleTurn: ((pcm: Uint8Array, id: string, direct?: DirectInput) => Promise<void>) | undefined

  async serveTurns(
    handler: (pcm: Uint8Array, id: string, direct?: DirectInput) => Promise<void>,
    signal: AbortSignal,
    openInput?: () => DirectInput,
  ): Promise<void> {
    signal.throwIfAborted()
    if (this.#handleTurn || this.#mic || this.#options.onTurn) throw new Error('Peer microphone already bound')
    this.#openInput = openInput
    this.#handleTurn = handler
    const stopped = new Deferred<void>()
    const stop = () => stopped.resolve()
    signal.addEventListener('abort', stop, { once: true })
    try {
      await Promise.race([this.closed, stopped.promise])
    } finally {
      signal.removeEventListener('abort', stop)
      this.#openInput = undefined
      this.#handleTurn = undefined
      this.#reset()
    }
  }

  showTurnStatus(id: string, status: string): void {
    if (this.#turn.phase === 'finalizing' && this.#turn.id === id) this.#status(id, status)
  }

  constructor(options: PeerOptions) {
    this.#options = options
    this.#now = options.now ?? (() => performance.now())
  }

  get connected(): boolean { return this.#state === 'ready' }

  async connect(signal: AbortSignal): Promise<DeviceCapabilities> {
    throwIfAborted(signal)
    const aborted = new Deferred<void>()
    const stop = () => aborted.reject(signal.reason)
    signal.addEventListener('abort', stop, { once: true })
    try {
      await Promise.race([this.#ready.promise, this.closed, aborted.promise])
      if (!this.connected) throw new Error('Peer closed before ready')
      return {
        maxPayload: 16384, microphonePcm: true, speakerPcm: true, speakerCredit: false,
        speakerRate24000: true, statusIcon: false, statusExtended: false, streamId: false, event: true,
      }
    } finally {
      signal.removeEventListener('abort', stop)
    }
  }

  #send(type: string, data: unknown, id: string = randomUUID()): void {
    if (this.connected) this.#options.send(JSON.stringify({ label: 'rtvi-ai', type, id, data }))
  }

  receiveControl(json: string): boolean {
    if (this.#state === 'closed' || Buffer.byteLength(json) > 16384) return false
    let message: unknown
    try { message = JSON.parse(json) } catch { return false }
    if (!record(message) || message.label !== 'rtvi-ai' || !identifier(message.id) || !record(message.data)) return false
    const { id, data, type } = message
    if (this.#state === 'waiting') {
      if (type !== 'client-ready' || data.version !== '2.5.0' ||
          !record(data.about) || !identifier(data.about.library)) return false
      this.#state = 'ready'
      this.#send('bot-ready', { version: '2.5.0', about: { mode: this.#options.mode } }, id)
      this.#ready.resolve()
      return true
    }
    if (type === 'ui-event' && this.#options.mode === 'ptt') {
      const event = data.payload
      if (!record(event) || event.schema !== STACKCHAN_EVENT_SCHEMA || event.source !== 'button' ||
          typeof event.type !== 'string' || data.event !== 'stackchan.' + event.type ||
          typeof event.turnId !== 'string') return false
      return this.#control(event.type, event.turnId)
    }
    if (type !== 'client-message' || !record(data.d) || !identifier(data.d.requestId)) return false
    const request = parseStackChanApplicationEvent(JSON.stringify(data.d))
    if (!request || (request.type !== 'conversation.start' && request.type !== 'conversation.stop') ||
        data.t !== 'stackchan.' + request.type) return false
    const now = this.#now()
    for (const [key, entry] of this.#requests) {
      if (entry.expires !== undefined && now > entry.expires) this.#requests.delete(key)
    }
    const existing = this.#requests.get(request.requestId)
    if (existing) {
      if (existing.name !== data.t) return false
      if (existing.result) this.#send('server-response', { t: data.t, d: existing.result }, id)
      else if (existing.ids.size < 8) existing.ids.add(id)
      else return false
      return true
    }
    if (!this.#listeners.size || this.#requests.size >= 64) return false
    this.#requests.set(request.requestId, { name: data.t, ids: new Set([id]) })
    for (const listener of this.#listeners) listener(request)
    return true
  }

  #control(type: string, id: string): boolean {
    const turn = this.#turn
    if (type === 'ptt.start') {
      const match = /^ptt-([a-f0-9]{8})-([1-9]\d{0,9})$/.exec(id)
      if (!match || Number(match[2]) > 0xffffffff || Number(match[2]) <= this.#maximum) return false
      this.#prefix ??= match[1]
      if (this.#prefix !== match[1]) return false
      this.#maximum = Number(match[2])
      if (turn.phase !== 'standby' || (!this.#mic && !this.#options.onTurn && !this.#handleTurn)) {
        this.#status(id, 'busy')
        return false
      }
      const start = this.#now()
      const history = this.#history.filter(frame => start - frame.at <= 400)
      const frames = history.map(frame => frame.data)
      const direct = this.#openInput?.()
      if (direct) for (const frame of frames) direct.append(frame)
      this.#turn = {
        direct, phase: 'recording', id, start, first: history.find(frame => frame.voiced)?.at,
        frames, bytes: frames.reduce((sum, frame) => sum + frame.length, 0),
      }
      this.#history = []
      this.#historyBytes = 0
      return true
    }
    if (turn.phase !== 'recording' || turn.id !== id) return false
    if (type === 'ptt.cancel') {
      this.#reset()
      return true
    }
    if (type !== 'ptt.finish') return false
    const timer = setTimeout(() => {
      try { this.#timeout(id) } catch { void this.close() }
    }, 1000)
    this.#turn = { ...turn, phase: 'draining', finish: this.#now(), silence: 0, timer }
    return true
  }

  #status(turnId: string, status: string): void {
    this.#send('server-message', { schema: STACKCHAN_EVENT_SCHEMA, type: 'ptt.status', turnId, status })
  }

  #timeout(id: string): void {
    this.#reset()
    this.#status(id, 'timeout')
  }

  #reset(discardTail = true): void {
    if (this.#turn.phase === 'recording' || this.#turn.phase === 'draining') this.#turn.direct?.cancel()
    if (this.#turn.phase === 'draining') clearTimeout(this.#turn.timer)
    if (discardTail && this.#turn.phase !== 'standby') this.#discardUntil = this.#now() + 400
    this.#turn = { phase: 'standby' }
    this.#history = []
    this.#historyBytes = 0
  }

  receivePcm(chunk: PcmChunk): void {
    if (!this.connected || chunk.sampleRate !== 16000 || chunk.channels !== 1 ||
        chunk.format !== 's16le' || !chunk.data.length || chunk.data.length % 2) return
    if (this.#options.mode === 'auto') {
      if (this.#mic && this.#mic.length < 50) this.#mic.push(chunk)
      return
    }
    const at = this.#now()
    const turn = this.#turn
    if (turn.phase === 'finalizing' || at < this.#discardUntil) return
    const data = Buffer.from(chunk.data)
    let energy = 0
    for (let i = 0; i < data.length; i += 2) energy += data.readInt16LE(i) ** 2
    const voiced = energy >= 330 ** 2 * data.length / 2
    if (turn.phase === 'standby') {
      this.#history.push({ at, data, voiced })
      this.#historyBytes += data.length
      while (this.#historyBytes > 400 * bytesPerMs) this.#historyBytes -= this.#history.shift()!.data.length
      return
    }
    turn.bytes += data.length
    if (turn.bytes > 120000 * bytesPerMs || (turn.phase === 'draining' && at - turn.finish >= 1000)) {
      this.#timeout(turn.id)
      return
    }
    if (turn.direct) turn.direct.append(data)
    else turn.frames.push(data)
    if (voiced) turn.first ??= at
    if (turn.phase === 'recording') return
    turn.silence = voiced ? 0 : turn.silence + data.length / bytesPerMs
    const wait = turn.first === undefined ? 400 : Math.min(400, Math.max(200, turn.first - turn.start + 40))
    if (turn.silence < 120 || at - turn.finish < wait) return
    clearTimeout(turn.timer)
    if (turn.first === undefined) {
      this.#reset(false)
      this.#status(turn.id, 'no-speech')
      return
    }
    const dataOut = turn.direct ? Buffer.alloc(0) : Buffer.concat(turn.frames)
    if (this.#handleTurn) {
      const pending = this.#turn = { phase: 'finalizing', id: turn.id } as const
      void this.#handleTurn(dataOut, turn.id, turn.direct).catch(() => {
        if (this.#turn === pending) this.#status(turn.id, 'Reply error')
      }).finally(() => {
        if (this.#turn === pending) this.#reset(false)
      })
    } else if (this.#options.onTurn) {
      this.#reset(false)
      this.#options.onTurn(dataOut, turn.id)
    } else {
      this.#turn = { phase: 'finalizing', id: turn.id }
      this.#mic?.push({ ...chunk, data: dataOut })
    }
  }

  async *microphone(signal: AbortSignal, onStarted?: () => void): AsyncIterable<PcmChunk> {
    throwIfAborted(signal)
    if (!this.connected || this.#mic || this.#handleTurn) throw new Error('Peer microphone unavailable')
    const queue = this.#mic = new AsyncQueue<PcmChunk>()
    const stop = () => { if (this.#mic === queue) void this.stopMicrophone() }
    signal.addEventListener('abort', stop, { once: true })
    try {
      onStarted?.()
      for await (const chunk of queue) {
        if (this.#mic !== queue) break
        if (this.#options.mode === 'auto') {
          yield chunk
          continue
        }
        // The upstream Opus sender buffers only ten frames. Pace each committed turn.
        for (let offset = 0; offset < chunk.data.length; offset += 640) {
          if (this.#mic !== queue) return
          yield { ...chunk, data: chunk.data.subarray(offset, offset + 640) }
          await delay(20, signal)
        }
        if (this.#mic === queue) this.#reset(false)
      }
    } finally {
      signal.removeEventListener('abort', stop)
      stop()
    }
  }

  async stopMicrophone(): Promise<void> {
    this.#mic?.close()
    this.#mic = undefined
    this.#reset()
  }

  playAudio(source: AsyncIterable<PcmChunk>, signal: AbortSignal): Promise<void> {
    if (!this.connected) throw new Error('Peer disconnected')
    return this.#options.play(source, signal)
  }

  onConversationRequest(listener: (request: ConversationRequestEvent) => void): () => void {
    this.#listeners.add(listener)
    return () => this.#listeners.delete(listener)
  }

  async sendConversationResult(result: ConversationResultEvent): Promise<void> {
    const request = this.#requests.get(result.requestId)
    if (!request || request.result) return
    request.result = result
    request.expires = this.#now() + 10000
    for (const id of request.ids) this.#send('server-response', { t: request.name, d: result }, id)
    request.ids.clear()
  }

  async setConversationState(state: ConversationState): Promise<void> {
    this.#send('server-message', { schema: STACKCHAN_EVENT_SCHEMA, type: 'conversation.status', state })
  }

  async setTaskState(state: TaskExecutionState): Promise<void> {
    this.#send('server-message', taskStatusEvent(randomUUID(), state))
  }

  async requestApproval(): Promise<'decline'> { return 'decline' }
  async notifyApprovalResolved(): Promise<void> {}
  async notifyApprovalSuspended(): Promise<void> {}

  #closing: Promise<void> | undefined

  close(): Promise<void> {
    return this.#closing ??= this.#teardown()
  }

  async #teardown(): Promise<void> {
    this.#state = 'closed'
    this.#closed.resolve(undefined)
    this.#requests.clear()
    this.#listeners.clear()
    await this.stopMicrophone()
    await this.#options.close()
  }
}
