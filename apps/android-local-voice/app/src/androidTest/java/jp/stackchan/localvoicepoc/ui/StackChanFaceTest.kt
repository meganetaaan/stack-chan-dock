package jp.stackchan.localvoicepoc.ui

import android.graphics.Bitmap
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.view.drawToBitmap
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import jp.stackchan.localvoicepoc.conversation.ConversationPhase
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class StackChanFaceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun captureFrame(): Bitmap = compose.runOnIdle {
        compose.activity.findViewById<View>(android.R.id.content).drawToBitmap()
    }

    @Test
    fun expressionsRespondToPhaseAndVolumeAndReturnToRest() {
        val phase = mutableStateOf(ConversationPhase.IDLE)
        val volume = mutableStateOf(0f)
        compose.setContent {
            StackChanTheme {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    StackChanFace(208.dp, phase.value, volume.value)
                }
            }
        }
        fun render(next: ConversationPhase, level: Float = 0f): Bitmap {
            compose.runOnIdle {
                phase.value = next
                volume.value = level
            }
            compose.mainClock.advanceTimeBy(1000)
            compose.waitForIdle()
            return captureFrame()
        }

        val rest = render(ConversationPhase.IDLE)
        // Keep the test clock independent of the device frame rate.
        val motionEnabled = android.animation.ValueAnimator.areAnimatorsEnabled()
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { phase.value = ConversationPhase.LISTENING }
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(64)
        compose.waitForIdle()
        val midway = captureFrame()
        compose.mainClock.autoAdvance = true
        val quiet = render(ConversationPhase.LISTENING)
        if (motionEnabled) {
            assertFalse("The lift should be visible mid-animation", rest.sameAs(midway))
            assertFalse("The lift should not jump directly to its endpoint", quiet.sameAs(midway))
        }
        assertFalse("Listening should lift the head", rest.sameAs(quiet))
        assertFalse("Volume should animate the eyes and halo", quiet.sameAs(render(ConversationPhase.RECORDING, .9f)))
        val thinking = render(ConversationPhase.THINKING)
        assertFalse("Thinking should shift the eyes", rest.sameAs(thinking))
        assertTrue("Transcription shares the thoughtful face", thinking.sameAs(render(ConversationPhase.TRANSCRIBING)))
        assertFalse("Speaking should open the mouth", quiet.sameAs(render(ConversationPhase.SPEAKING)))
        assertTrue("Stop should reset the face", rest.sameAs(render(ConversationPhase.IDLE)))
    }
}
