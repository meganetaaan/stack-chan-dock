import { decodePcm16Le, pcmChunk } from './pcm.js'
import type { AssistantSpeech } from './irodori.js'

// Irodori emits 24 kHz mono PCM. Keep 120 ms after the last voiced
// frame. Flush internal pauses unchanged as soon as speech resumes.
export function trimIrodoriEnd(speak: AssistantSpeech): AssistantSpeech {
  return async function* (text, signal) {
    const frameBytes = 960 // 20 ms
    const quiet: Buffer[] = []
    let rest = Buffer.alloc(0)
    let keep = Infinity
    for await (const chunk of speak(text, signal)) {
      const bytes = Buffer.concat([rest, chunk.data])
      let i = 0
      for (; i + frameBytes <= bytes.length; i += frameBytes) {
        const frame = bytes.subarray(i, i + frameBytes)
        const samples = decodePcm16Le(frame)
        const power = samples.reduce((sum, x) => sum + x * x, 0) / samples.length
        if (power >= 320 ** 2) {
          keep = 6
          while (quiet.length) yield pcmChunk(quiet.shift()!, 24000)
          yield pcmChunk(frame, 24000)
        } else if (keep > 0) {
          yield pcmChunk(frame, 24000)
          keep--
        } else {
          quiet.push(frame)
          // Bound lookahead to two seconds without flushing the entire tail.
          if (quiet.length > 100) yield pcmChunk(quiet.shift()!, 24000)
        }
      }
      rest = bytes.subarray(i)
    }
    if (rest.length) {
      const samples = decodePcm16Le(rest)
      if (samples.some(x => Math.abs(x) > 960)) {
        for (const frame of quiet) yield pcmChunk(frame, 24000)
      }
      yield pcmChunk(rest, 24000)
    }
  }
}
