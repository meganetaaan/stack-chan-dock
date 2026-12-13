package jp.stackchan.localvoicepoc.ui

import jp.stackchan.localvoicepoc.SdkBootstrap
import jp.stackchan.localvoicepoc.audio.ConversationAudioMode
import jp.stackchan.localvoicepoc.conversation.ConversationPhase
import jp.stackchan.localvoicepoc.voicevox.TtsBackend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingTest {
    private val prepared = MainUiState(
        startupStatus = AppStartupStatus.SETUP_REQUIRED,
        sdkStatus = SdkBootstrap.Status.Ready,
        modelsReady = true,
        piperLoaded = true,
    )

    @Test
    fun phoneNeedsNoPermissionUntilConversationStarts() {
        for (status in UsbConnectionStatus.entries) {
            val state = prepared.copy(usbStatus = status)
            assertTrue(state.canFinishSetup(ConversationAudioMode.PHONE))
            assertEquals(status == UsbConnectionStatus.READY, state.canFinishSetup(ConversationAudioMode.DOCK))
        }
    }

    @Test
    fun settingsUpdatesDoNotRestartCompletedOnboarding() {
        val returningUser = prepared.copy(startupStatus = AppStartupStatus.READY)
        assertEquals(AppStartupStatus.READY, returningUser.afterAssetPreparation)
        assertEquals(AppStartupStatus.SETUP_REQUIRED, prepared.afterAssetPreparation)
    }

    @Test
    fun setupBlocksIncompleteOrConflictingOperations() {
        listOf(
            prepared.copy(startupStatus = AppStartupStatus.READY),
            prepared.copy(modelsReady = false),
            prepared.copy(piperLoaded = false),
            prepared.copy(audioTransition = true),
            prepared.copy(ttsPreviewRunning = true),
            prepared.copy(phase = ConversationPhase.RECORDING),
        ).forEach {
            assertFalse(it.canFinishSetup(ConversationAudioMode.PHONE))
        }
    }

    @Test
    fun changingVoiceAfterRestoreFailureAllowsRecovery() {
        val state = prepared.copy(
            startupStatus = AppStartupStatus.FAILED,
            ttsBackend = TtsBackend.POCKET,
            piperLoaded = false,
            pocketLoaded = true,
        )
        assertTrue(state.canFinishSetup(ConversationAudioMode.PHONE))
    }

    @Test
    fun diskErrorGivesActionWithoutExposingLocalFilePath() {
        val state = prepared.copy(error = "ENOSPC /data/example")
        assertTrue(state.setupErrorMessage().contains("空き容量を増やして"))
        assertFalse(state.setupErrorMessage().contains("/data"))
    }
}
