package jp.stackchan.localvoicepoc.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performScrollToNode
import jp.stackchan.localvoicepoc.SdkBootstrap
import jp.stackchan.localvoicepoc.audio.ConversationAudioMode
import jp.stackchan.localvoicepoc.conversation.ConversationPhase
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class StackChanScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun phoneButtonStartsAndFinishesOneTurn() {
        var starts = 0
        var sends = 0
        val state = androidx.compose.runtime.mutableStateOf(
            MainUiState(
                startupStatus = AppStartupStatus.READY,
                sdkStatus = SdkBootstrap.Status.Ready,
                modelsReady = true,
                piperLoaded = true,
                audioMode = ConversationAudioMode.PHONE,
                microphoneGranted = true,
            ),
        )
        composeRule.setStackChanScreen(
            state.value,
            current = { state.value },
            start = {
                starts++
                state.value = state.value.copy(phase = ConversationPhase.RECORDING)
            },
            finish = { sends++ },
        )
        composeRule.onNodeWithText("話しかける").performClick()
        composeRule.onNodeWithText("応答する").performClick()
        composeRule.runOnIdle {
            assertEquals(1, starts)
            assertEquals(1, sends)
        }
    }

    @Test
    fun physicalRecordingCanOnlyBeCancelledOnScreen() {
        var stops = 0
        composeRule.setStackChanScreen(
            MainUiState(
                startupStatus = AppStartupStatus.READY,
                sdkStatus = SdkBootstrap.Status.Ready,
                modelsReady = true,
                piperLoaded = true,
                usbStatus = UsbConnectionStatus.READY,
                phase = ConversationPhase.RECORDING,
                physicalPtt = true,
            ),
            stop = { stops++ },
        )
        composeRule.onNodeWithText("処理を中断").performClick()
        composeRule.runOnIdle { assertEquals(1, stops) }
    }

    @Test
    fun setupOpensModelSelectionAndOptionalPttImport() {
        composeRule.setStackChanScreen(
            MainUiState(
                startupStatus = AppStartupStatus.SETUP_REQUIRED,
                sdkStatus = SdkBootstrap.Status.Ready,
                piperAarPresent = true,
            ),
        )

        composeRule.onNodeWithText("設定で準備").performClick()
        composeRule.onNodeWithText("会話モデル").assertIsDisplayed()
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("日本語 ZIP を取り込む"))
        composeRule.onNodeWithText("日本語 ZIP を取り込む").assertIsDisplayed()
    }

    @Test
    fun conversationIsDisabledUntilUsbIsConnected() {
        composeRule.setStackChanScreen(
            MainUiState(
                startupStatus = AppStartupStatus.READY,
                sdkStatus = SdkBootstrap.Status.Ready,
                modelsReady = true,
                piperLoaded = true,
                usbStatus = UsbConnectionStatus.DISCONNECTED,
            ),
        )

        composeRule.onNodeWithText("接続端末が見つかりません").assertIsDisplayed()
        composeRule.onNodeWithText("話しかける").assertIsNotEnabled()
        composeRule.onNodeWithContentDescription("設定").assertIsDisplayed()
    }
}

private fun ComposeContentTestRule.setStackChanScreen(
    state: MainUiState,
    current: () -> MainUiState = { state },
    start: () -> Unit = {},
    finish: () -> Unit = {},
    stop: () -> Unit = {},
) {
    setContent {
        StackChanTheme {
            StackChanScreen(
                state = current(),
                onGemmaModelSelected = {},
                onPrepareModels = {},
                onPickPiperModel = {},
                onPickPiperConfig = {},
                onPickDictionary = {},
                onPrepareRecommendedPiper = {},
                onConfirmRecommendedPiperTerms = {},
                onDismissRecommendedPiperTerms = {},
                onLoadPiper = {},
                onAutomaticModeChanged = {},
                onStartAutomatic = {},
                onStopConversation = stop,
                onStartPushToTalk = start,
                onStopPushToTalk = finish,
                onRetryUsbConnection = {},
                onFinishSetup = {},
                onRetryStartup = {},
                onDismissError = {},
            )
        }
    }
}
