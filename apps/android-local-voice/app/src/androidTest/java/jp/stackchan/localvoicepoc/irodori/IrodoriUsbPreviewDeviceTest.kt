package jp.stackchan.localvoicepoc.irodori

import android.os.Bundle
import androidx.test.platform.app.InstrumentationRegistry
import jp.stackchan.localvoicepoc.audio.AndroidPcmAudioSink
import jp.stackchan.localvoicepoc.voicevox.SelectableSynthesizer
import jp.stackchan.localvoicepoc.voicevox.TtsBackend
import jp.stackchan.localvoicepoc.voicevox.TtsTiming
import jp.stackchan.localvoicepoc.voicevox.playTtsPreview
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import android.os.SystemClock
import org.junit.Assume.assumeTrue
import org.junit.Test

class IrodoriUsbPreviewDeviceTest {
    @Test fun previewsThroughAndroidAudioTrack() {
        val mode = InstrumentationRegistry.getArguments().getString("irodoriUsbEval")
        assumeTrue(mode == "yes" || mode == "local")
        runBlocking {
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            val synth = SelectableSynthesizer(instrumentation.targetContext)
            try {
                val loadStart = SystemClock.elapsedRealtime()
                if (mode == "local") {
                    synth.select(TtsBackend.IRODORI_LOCAL)
                    synth.loadLocalIrodori(IrodoriLocalAssets(instrumentation.targetContext))
                } else {
                    synth.select(TtsBackend.IRODORI)
                    synth.loadIrodori("http://127.0.0.1:18765", "")
                }
                instrumentation.sendStatus(2, Bundle().apply { putLong("irodoriLoadMs", SystemClock.elapsedRealtime() - loadStart) })
                assertTrue(synth.isLoaded)
                repeat(5) { index ->
                    val timing = TtsTiming("Irodori Android preview $index")
                    val sink = AndroidPcmAudioSink(timing)
                    try {
                        playTtsPreview(synth.withTiming(timing), sink, timing)
                        val metrics = timing.snapshot()
                        assertEquals(if (mode == "local") "48000" else "24000", metrics["sampleRate"])
                        assertTrue((metrics["audioFrames"]?.toLongOrNull() ?: 0L) > 0)
                        assertTrue(metrics.containsKey("generationToObservedPlaybackHead"))
                        instrumentation.sendStatus(2, Bundle().apply {
                            putString("irodoriTrial", index.toString())
                            listOf("generationToFirstPcm", "generationToObservedPlaybackHead", "generationToCompletion", "audioFrames").forEach { key ->
                                putString(key, metrics.getValue(key))
                            }
                        })
                    } finally {
                        sink.stop()
                    }
                }
            } finally {
                synth.close()
            }
        }
    }
}
