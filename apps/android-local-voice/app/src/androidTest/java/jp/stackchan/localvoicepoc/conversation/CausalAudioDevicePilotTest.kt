package jp.stackchan.localvoicepoc.conversation

import android.os.SystemClock
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import jp.stackchan.localvoicepoc.audio.AndroidPcmAudioSink
import jp.stackchan.localvoicepoc.audio.PcmAudioSink
import jp.stackchan.localvoicepoc.audio.PcmAudioSource
import jp.stackchan.localvoicepoc.audio.PcmWav
import jp.stackchan.localvoicepoc.model.LanguageModelCatalog
import jp.stackchan.localvoicepoc.model.LiteRtGemmaLanguageModel
import jp.stackchan.localvoicepoc.piper.PiperAssetStore
import jp.stackchan.localvoicepoc.piper.PiperPlusReflectionSynthesizer
import jp.stackchan.localvoicepoc.speech.LocalSpeechRecognizer
import jp.stackchan.localvoicepoc.speech.VoskPttRecognizer
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class CausalAudioDevicePilotTest {
    @Test
    fun replayFixtureThroughCausalOrVoskPtt(): Unit = runBlocking {
        val arguments = InstrumentationRegistry.getArguments()
        assumeTrue("Manual opt-in", arguments.getString("causalAudioPilot") == "true")
        val mode = arguments.getString("pttMode") ?: error("Use pttMode gemma or vosk")
        check(mode == "gemma" || mode == "vosk")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val voices = PiperAssetStore(context).current()
        check(voices.isComplete) { "Install the Piper voice in the app first" }
        val fixtureName = arguments.getString("fixture", "digits")
        val names = if (fixtureName == "all") STANDARD_FIXTURES else listOf(fixtureName)
        check(names.all { it in STANDARD_FIXTURES })
        val fixtureDirectory = context.filesDir.resolve("ptt-gemma-fixtures")
        val dumpReference = arguments.getString("dumpSyntheticTts") == "true"
        check(!dumpReference || fixtureName in listOf("digits", "name"))
        val reference = if (dumpReference) {
            val path = fixtureDirectory.resolve("tts-reference.wav")
            check(!path.exists() || path.delete())
            ReferenceSink(AndroidPcmAudioSink(), path)
        } else null
        val vosk = VoskPttRecognizer(context.filesDir)
        val llm = LiteRtGemmaLanguageModel(context)
        val tts = PiperPlusReflectionSynthesizer(context)
        val causal = CausalGemmaClient(context.noBackupFilesDir.resolve("causal-gemma-loopback-key"))
        val source = ReplaySource()
        val trace = Channel<String>(Channel.UNLIMITED)
        val responses = Channel<ConversationEvent>(Channel.UNLIMITED)
        val engine = ConversationEngine(
            audioSource = source,
            audioSink = reference ?: AndroidPcmAudioSink(),
            synthesizer = tts,
            speechRecognizer = object : LocalSpeechRecognizer {
                override val isLoaded = false
                override suspend fun load(modelDirectory: File) = error("Unexpected model load")
                override suspend fun transcribe(pcm16Le: ByteArray, sampleRate: Int): String =
                    error("Incremental Vosk failed; no fallback in the A/B pilot")
                override fun close() = Unit
            },
            languageModel = llm,
            pttRecognizer = vosk.takeIf { mode == "vosk" },
            causalAudioPtt = { causal.takeIf { mode == "gemma" } },
            evaluatePtt = true,
            reportPtt = { row ->
                Log.i(TAG, "trace $row")
                trace.trySend(row)
            },
        )
        val observer = launch(start = CoroutineStart.UNDISPATCHED) {
            engine.events.collect { event ->
                when (event) {
                    is ConversationEvent.PhaseChanged -> if (event.phase == ConversationPhase.SPEAKING) {
                        Log.i(TAG, "speaker-begin wallMs=${System.currentTimeMillis()} elapsedNs=${SystemClock.elapsedRealtimeNanos()}")
                    }
                    is ConversationEvent.AssistantText, is ConversationEvent.Failure -> responses.send(event)
                    else -> Unit
                }
            }
        }
        try {
            if (mode == "vosk") {
                check(vosk.installed) { "Install the Japanese Vosk model in the app first" }
                val spec = LanguageModelCatalog.GEMMA_E2B
                val model = context.noBackupFilesDir.resolve("models/${spec.id}/${spec.fileName}")
                check(model.isFile && model.length() == spec.expectedBytes)
                Log.i(TAG, "Vosk baseline with ${llm.prepare(spec, model)} LLM backend")
            }
            tts.load(voices)
            Log.i(TAG, "ready mode=$mode backend=Piper sink=AndroidAudioTrack")
            for (name in names) {
                val fixture = fixtureDirectory.resolve("$name.wav")
                check(fixture.length() in 8_044L..960_044L)
                val wav = fixture.readBytes()
                val pcm = PcmWav.decode(wav, 16_000, (wav.size - 44) / 2)
                source.reset()
                engine.startPushToTalk()
                val startedNs = System.nanoTime()
                for (offset in pcm.indices step 640) {
                    val end = minOf(offset + 640, pcm.size)
                    val target = startedNs + (end * 1_000_000_000L / 32_000)
                    val waitNs = (target - System.nanoTime()).coerceAtLeast(0)
                    delay((waitNs + 999_999) / 1_000_000)
                    source.send(pcm.copyOfRange(offset, end))
                }
                val releaseNs = System.nanoTime()
                Log.i(TAG, "release fixture=$name mode=$mode wallMs=${System.currentTimeMillis()} nanoTime=$releaseNs")
                engine.stopPushToTalkAndProcess(releaseNs)
                val event = withTimeout(75_000) { responses.receive() }
                val timing = withTimeout(75_000) { trace.receive() }
                when (event) {
                    is ConversationEvent.AssistantText -> Log.i(TAG, "answer fixture=$name mode=$mode text=${event.text}")
                    is ConversationEvent.Failure -> error(event.message)
                    else -> error("Unexpected event")
                }
                check(!timing.contains("\"queuedNs\":null")) { "Piper did not reach the speaker queue" }
                withTimeout(5_000) { while (engine.hasSession) delay(5) }
            }
            reference?.save()
        } finally {
            observer.cancel()
            engine.close()
            withTimeout(30_000) { engine.awaitClosed() }
            causal.close()
        }
    }

    private class ReferenceSink(private val sink: PcmAudioSink, private val path: File) : PcmAudioSink by sink {
        private var rate = 0
        private var size = 0
        private val sampleBytes = ByteArray(384_000)

        override suspend fun begin(sampleRate: Int) {
            sink.begin(sampleRate)
            check(rate == 0 || rate == sampleRate)
            rate = sampleRate
        }

        override suspend fun write(samples: ShortArray) {
            sink.write(samples)
            val limit = minOf(samples.size, (sampleBytes.size - size) / 2)
            for (i in 0 until limit) {
                val sample = samples[i].toInt()
                sampleBytes[size++] = sample.toByte()
                sampleBytes[size++] = (sample shr 8).toByte()
            }
        }

        fun save() {
            check(size > 0)
            path.writeBytes(PcmWav.encode(sampleBytes.copyOf(size), rate))
            Log.i(TAG, "synthetic-reference file=${path.name} rate=$rate samples=${size / 2}")
        }
    }

    private class ReplaySource : PcmAudioSource {
        override val sampleRate = 16_000
        override val channelCount = 1
        override val bytesPerSample = 2
        private var input = Channel<ByteArray>(300)
        override fun chunks() = input.receiveAsFlow()
        suspend fun send(frame: ByteArray) { input.send(frame) }
        fun reset() { stop(); input = Channel(300) }
        override fun stop() { input.close() }
    }

    private companion object {
        const val TAG = "DockGemmaCausalPilot"
        val STANDARD_FIXTURES = listOf("literal", "digits", "name", "correction", "time", "color", "add", "negation")
    }
}
