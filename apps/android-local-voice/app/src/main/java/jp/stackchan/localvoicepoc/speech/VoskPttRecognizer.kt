package jp.stackchan.localvoicepoc.speech

import com.google.gson.JsonParser
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File

class VoskPttRecognizer(filesDir: File) : PttRecognizer {
    private val directory = File(filesDir, PttModel.NAME)
    val installed get() = directory.isDirectory
    @Volatile var enabled = true
    private var model: Model? = null
    private var closed = false

    @Synchronized
    override fun open(sampleRate: Int): PttStream? {
        if (!enabled || closed || sampleRate != 16_000 || !installed) return null
        val loaded = model ?: run {
            LibVosk.setLogLevel(LogLevel.WARNINGS)
            Model(directory.absolutePath).also { model = it }
        }
        return Stream(Recognizer(loaded, sampleRate.toFloat()))
    }

    @Synchronized
    override fun close() {
        closed = true
        model?.close()
        model = null
    }

    private class Stream(private val decoder: Recognizer) : PttStream {
        private val transcript = StringBuilder()
        private var finished = false
        private var closed = false

        override fun accept(pcm16Le: ByteArray) {
            check(!finished && !closed)
            require(pcm16Le.size % 2 == 0)
            if (pcm16Le.isEmpty()) return
            // A pause can complete a segment while the user still holds the button.
            if (decoder.acceptWaveForm(pcm16Le, pcm16Le.size)) appendSegment(decoder.result)
        }

        override fun finish(): String {
            check(!finished && !closed)
            finished = true
            appendSegment(decoder.finalResult)
            return transcript.toString()
        }

        private fun appendSegment(json: String) {
            val text = JsonParser.parseString(json).asJsonObject.get("text").asString.trim()
            if (text.isEmpty()) return
            if (transcript.isNotEmpty()) transcript.append(' ')
            transcript.append(text)
        }

        override fun close() {
            if (closed) return
            closed = true
            decoder.close()
        }
    }
}
