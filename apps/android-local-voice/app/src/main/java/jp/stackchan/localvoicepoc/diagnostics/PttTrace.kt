package jp.stackchan.localvoicepoc.diagnostics

import com.google.gson.GsonBuilder
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

internal class PttTrace(
    remoteStartNs: Long?,
) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<PttTrace> {
        private val first = AtomicBoolean(true)
        private val gson = GsonBuilder().serializeNulls().create()
    }

    private val startNs = remoteStartNs ?: System.nanoTime()
    private val remote = remoteStartNs != null
    private val id = UUID.randomUUID().toString()
    private val cold = first.getAndSet(false)
    @Volatile var releaseNs: Long? = null
    var lastPcmNs: Long? = null
    var firstAcceptNs: Long? = null
    var finalNs: Long? = null
    var textNs: Long? = null
    var sentenceNs: Long? = null
    var ttsNs: Long? = null
    var queuedNs: Long? = null
    var pcmBytesBeforeRelease = 0
    var mode = "whisper"
    var outcome = "error"

    fun json(usb: Boolean): String = gson.toJson(
        mapOf(
            "id" to id,
            "route" to if (usb) "usb" else "phone",
            "trigger" to if (remote) "host" else "app",
            "cold" to cold,
            "mode" to mode,
            "outcome" to outcome,
            "startNs" to startNs,
            "releaseNs" to releaseNs,
            "lastPcmNs" to lastPcmNs,
            "firstAcceptNs" to firstAcceptNs,
            "finalNs" to finalNs,
            "pcmBytesBeforeRelease" to pcmBytesBeforeRelease,
            "textNs" to textNs,
            "sentenceNs" to sentenceNs,
            "ttsNs" to ttsNs,
            "queuedNs" to queuedNs,
        ),
    )
}
