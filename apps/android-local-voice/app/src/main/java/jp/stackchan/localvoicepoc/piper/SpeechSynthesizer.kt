package jp.stackchan.localvoicepoc.piper

import kotlinx.coroutines.flow.Flow

interface SpeechSynthesizer : AutoCloseable {
    data class AudioChunk(val sampleRate: Int, val samples: ShortArray)

    val isLoaded: Boolean
    fun synthesize(text: String): Flow<AudioChunk>
    /** Counts the normalized input including any punctuation added for synthesis. */
    val tokenCount: ((String) -> Int)? get() = null
    fun cancel()
}
