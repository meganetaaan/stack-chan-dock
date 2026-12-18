package jp.stackchan.localvoicepoc.conversation

import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import jp.stackchan.localvoicepoc.audio.AndroidPcmAudioSink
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
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class DirectAudioDevicePilotTest {
    @Test
    fun replaySamePcmThroughBothPttPaths() = runBlocking {
        val arguments = InstrumentationRegistry.getArguments()
        assumeTrue("Manual opt-in", arguments.getString("directAudioPilot") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val spec = LanguageModelCatalog.GEMMA_E2B
        val model = context.noBackupFilesDir.resolve("models/${spec.id}/${spec.fileName}")
        check(model.isFile && model.length() == spec.expectedBytes) { "Install Gemma 4 E2B in the app first" }
        val voices = PiperAssetStore(context).current()
        check(voices.isComplete) { "Install the Piper voice in the app first" }
        val fixtures = context.filesDir.resolve("ptt-gemma-fixtures").listFiles()
            .orEmpty().filter { it.extension == "wav" }.sortedBy { it.name }
        check(fixtures.isNotEmpty() && fixtures.size <= 16) { "Provide 1–16 approved Japanese WAV fixtures" }

        val vosk = VoskPttRecognizer(context.filesDir)
        check(vosk.installed) { "Install the Japanese incremental STT model first" }
        val llm = LiteRtGemmaLanguageModel(context, enableDirectAudio = true)
        val tts = PiperPlusReflectionSynthesizer(context)
        val source = ReplaySource()
        val sink = AndroidPcmAudioSink()
        val trace = Channel<String>(Channel.UNLIMITED)
        val response = Channel<ConversationEvent>(Channel.UNLIMITED)
        var direct = false
        val engine = ConversationEngine(
            audioSource = source,
            audioSink = sink,
            synthesizer = tts,
            speechRecognizer = object : LocalSpeechRecognizer {
                override val isLoaded = false
                override suspend fun load(modelDirectory: File) = error("Unexpected model load")
                override suspend fun transcribe(pcm16Le: ByteArray, sampleRate: Int): String =
                    error("Incremental Vosk failed; no fallback in the A/B pilot")
                override fun close() = Unit
            },
            languageModel = llm,
            pttRecognizer = vosk,
            directAudioPtt = { direct },
            evaluatePtt = true,
            reportPtt = { trace.trySend(it) },
        )
        val observer = launch(start = CoroutineStart.UNDISPATCHED) {
            engine.events.collect { event ->
                if (event is ConversationEvent.AssistantText || event is ConversationEvent.Failure) response.send(event)
            }
        }
        try {
            val backend = llm.prepare(spec, model)
            Log.i("DockGemmaPilot", "model=${spec.id} backend=$backend tts=Piper sink=AndroidAudioTrack")
            tts.load(voices)
            for ((index, fixture) in fixtures.withIndex()) {
                check(fixture.length() in 8_044L..960_044L)
                val wav = fixture.readBytes()
                val pcm = PcmWav.decode(wav, 16_000, (wav.size - 44) / 2)
                val order = if (index % 2 == 0) listOf(false, true) else listOf(true, false)
                for (mode in order) {
                    direct = mode
                    source.reset()
                    engine.startPushToTalk()
                    for (offset in pcm.indices step 640) {
                        source.send(pcm.copyOfRange(offset, minOf(offset + 640, pcm.size)))
                        delay(20L)
                    }
                    engine.stopPushToTalkAndProcess()
                    val event = withTimeout(120_000) { response.receive() }
                    val timing = withTimeout(120_000) { trace.receive() }
                    withTimeout(5_000) { while (engine.hasSession) delay(5) }
                    Log.i("DockGemmaPilot", "${fixture.name} direct=$mode $timing")
                    when (event) {
                        is ConversationEvent.AssistantText -> Log.i("DockGemmaPilot", "answer=${event.text}")
                        is ConversationEvent.Failure -> error(event.message)
                        else -> error("Unexpected event")
                    }
                    assertTrue("First audio must reach Android's playback queue", !timing.contains("\"queuedNs\":null"))
                }
            }
        } finally {
            observer.cancel()
            engine.stop()
            engine.close()
            withTimeout(30_000) { engine.awaitClosed() }
            vosk.close()
        }
    }

    private class ReplaySource : PcmAudioSource {
        override val sampleRate = 16_000
        override val channelCount = 1
        override val bytesPerSample = 2
        private var input = Channel<ByteArray>(Channel.UNLIMITED)
        override fun chunks() = input.receiveAsFlow()
        suspend fun send(frame: ByteArray) = input.send(frame)
        fun reset() { stop(); input = Channel(Channel.UNLIMITED) }
        override fun stop() { input.close() }
    }
}
