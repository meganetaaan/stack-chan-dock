package jp.stackchan.localvoicepoc.conversation

import jp.stackchan.localvoicepoc.diagnostics.PttTrace
import jp.stackchan.localvoicepoc.speech.PttRecognizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.ByteArrayOutputStream

internal class PttAudio(
    scope: CoroutineScope,
    private val sampleRate: Int,
    private val trace: PttTrace,
    recognizer: PttRecognizer?,
    batch: Boolean,
) {
    private val recording = ByteArrayOutputStream()
    private val frames = Channel<ByteArray>(capacity = 1_500)
    private val decode = scope.async(Dispatchers.Default, start = if (batch) CoroutineStart.LAZY else CoroutineStart.DEFAULT) {
        try {
            recognizer?.open(sampleRate)?.use { stream ->
                trace.mode = if (batch) "batch" else "stream"
                for (frame in frames) {
                    currentCoroutineContext().ensureActive()
                    if (trace.firstAcceptNs == null) trace.firstAcceptNs = System.nanoTime()
                    stream.accept(frame)
                }
                currentCoroutineContext().ensureActive()
                stream.finish().also { trace.finalNs = System.nanoTime() }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            trace.mode = "fallback"
            null
        } catch (_: LinkageError) {
            trace.mode = "fallback"
            null
        } finally {
            frames.cancel()
        }
    }

    val tooShort get() = recording.size() < sampleRate * 2 / 4

    fun accept(chunk: ByteArray) {
        if (chunk.isEmpty()) return
        trace.lastPcmNs = System.nanoTime()
        require(chunk.size % 2 == 0)
        check(recording.size() + chunk.size <= sampleRate * 2 * 30) { "録音は30秒以内にしてください" }
        recording.write(chunk)
        val sent = frames.trySend(chunk)
        if (sent.isFailure && !sent.isClosed) frames.close(IllegalStateException("Decoder queue full"))
    }

    suspend fun finish(): Pair<ByteArray, String?> {
        frames.close()
        decode.start()
        return recording.toByteArray() to decode.await()
    }

    fun cancel() {
        decode.cancel()
        frames.cancel()
    }
}
