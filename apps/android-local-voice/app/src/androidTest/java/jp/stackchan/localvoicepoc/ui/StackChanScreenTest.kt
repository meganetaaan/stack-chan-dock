package jp.stackchan.localvoicepoc.ui

import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import jp.stackchan.localvoicepoc.SdkBootstrap
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import jp.stackchan.localvoicepoc.audio.ConversationAudioMode
import org.junit.Assert.assertEquals
import jp.stackchan.localvoicepoc.conversation.ConversationPhase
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
        composeRule.onNodeWithText("話し終わった").performClick()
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
            onStop = { stops++ },
        )
        composeRule.onNodeWithText("録音を取り消す").performClick()
        composeRule.runOnIdle { assertEquals(1, stops) }
    }

    @Test
    fun settingsShowEverydayChoicesBeforeDiagnostics() {
        composeRule.setStackChanScreen(
            MainUiState(
                startupStatus = AppStartupStatus.READY,
                sdkStatus = SdkBootstrap.Status.Ready,
                modelsReady = true,
                piperAarPresent = true,
                piperLoaded = true,
            ),
        )
        composeRule.onNodeWithContentDescription("設定").performClick()
        composeRule.onNodeWithText("スマホで音声を試聴").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("詳細な音声診断").assertDoesNotExist()
        composeRule.onNodeWithText("MCP接続先を追加").assertDoesNotExist()
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("押して話すときの音声認識"))
        composeRule.onNodeWithText("押して話すときの音声認識").performClick()
        composeRule.onNodeWithText("日本語 ZIP を取り込む").performScrollTo().assertIsDisplayed()
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("詳細設定"))
        composeRule.onNodeWithText("詳細設定").performClick()
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("詳細な音声診断"))
        composeRule.onNodeWithText("詳細な音声診断").assertIsDisplayed()
    }

    @Test
    fun retakingARecordingRequiresConfirmation() {
        var started = 0
        composeRule.setContent {
            StackChanTheme {
                jp.stackchan.localvoicepoc.recording.ReferenceRecordingScreen(
                    state = jp.stackchan.localvoicepoc.recording.ReferenceRecordingState(
                        open = true,
                        draft = jp.stackchan.localvoicepoc.recording.RecordingDraft(ByteArray(48000), 24000),
                    ),
                    microphoneGranted = true,
                    onBack = {},
                    onStart = { started++ },
                    onStop = {},
                    onPlay = {},
                    onStopPlayback = {},
                    onName = {},
                    onSave = {},
                )
            }
        }
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("録り直す"))
        composeRule.onNodeWithText("録り直す").performClick()
        composeRule.onNodeWithText("録り直しますか？").assertIsDisplayed()
        composeRule.onNodeWithText("キャンセル").performClick()
        composeRule.runOnIdle { assertEquals(0, started) }
    }

    @Test
    fun setupStartsWithRecommendedData() {
        composeRule.setStackChanScreen(
            MainUiState(
                startupStatus = AppStartupStatus.SETUP_REQUIRED,
                sdkStatus = SdkBootstrap.Status.Ready,
                piperAarPresent = true,
            ),
        )

        composeRule.onNodeWithText("ｽﾀｯｸﾁｬﾝと話そう").assertIsDisplayed()
        composeRule.onNodeWithText("会話の準備を始める").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("音声ランタイム").assertDoesNotExist()
    }

    @Test
    fun setupSelectsPhoneWithoutUsbOrMicrophonePermission() {
        var selected: ConversationAudioMode? = null
        composeRule.setStackChanScreen(
            MainUiState(
                startupStatus = AppStartupStatus.SETUP_REQUIRED,
                sdkStatus = SdkBootstrap.Status.Ready,
                modelsReady = true,
                piperLoaded = true,
            ),
            onFinishSetup = { selected = it },
        )
        composeRule.onNodeWithText("スマホだけで話す").performScrollTo().performClick()
        composeRule.runOnIdle { assertEquals(ConversationAudioMode.PHONE, selected) }
    }

    @Test
    fun aDeniedMicrophoneLeavesBothRecoveryPathsVisible() {
        composeRule.setStackChanScreen(
            MainUiState(
                startupStatus = AppStartupStatus.READY,
                sdkStatus = SdkBootstrap.Status.Ready,
                modelsReady = true,
                piperLoaded = true,
                audioMode = ConversationAudioMode.PHONE,
                microphoneDenied = true,
            ),
        )
        composeRule.onNodeWithText("マイクを許可").assertIsDisplayed()
        composeRule.onNodeWithText("権限の設定を開く").assertIsDisplayed()
        composeRule.onNodeWithText("話しかける").assertDoesNotExist()
    }

    @Test
    fun setupFailureCanBeRetriedInPlace() {
        var retries = 0
        composeRule.setStackChanScreen(
            MainUiState(
                startupStatus = AppStartupStatus.FAILED,
                sdkStatus = SdkBootstrap.Status.Ready,
                startupMessage = "保存したデータを読み込めませんでした",
            ),
            onRetry = { retries++ },
        )
        composeRule.onNodeWithText("もう一度試す").performClick()
        composeRule.runOnIdle { assertEquals(1, retries) }
    }

    @Test
    fun activeConversationKeepsStopInReach() {
        var stopped = false
        composeRule.setStackChanScreen(
            MainUiState(
                startupStatus = AppStartupStatus.READY,
                sdkStatus = SdkBootstrap.Status.Ready,
                modelsReady = true,
                piperLoaded = true,
                automaticMode = true,
                phase = jp.stackchan.localvoicepoc.conversation.ConversationPhase.LISTENING,
                audioMode = ConversationAudioMode.PHONE,
                microphoneGranted = true,
            ),
            onStop = { stopped = true },
        )
        composeRule.onNodeWithContentDescription("設定").assertIsNotEnabled()
        composeRule.onNodeWithText("スマホのマイク使用中").assertIsDisplayed()
        composeRule.onNodeWithText("自動会話を停止").performClick()
        composeRule.runOnIdle { assertEquals(true, stopped) }
    }

    @Test
    fun conversationIsDisabledUntilUsbIsConnected() {
        var selected: ConversationAudioMode? = null
        composeRule.setStackChanScreen(
            MainUiState(
                startupStatus = AppStartupStatus.READY,
                sdkStatus = SdkBootstrap.Status.Ready,
                modelsReady = true,
                piperLoaded = true,
                usbStatus = UsbConnectionStatus.DISCONNECTED,
            ),
            onSelect = { selected = it },
        )

        composeRule.onNodeWithText("USBでつないでね").assertIsDisplayed()
        composeRule.onNodeWithText("話しかける").assertIsNotEnabled()
        composeRule.onNodeWithContentDescription("設定").assertIsDisplayed()
        composeRule.onNodeWithText("スマホで話す").performClick()
        composeRule.runOnIdle { assertEquals(ConversationAudioMode.PHONE, selected) }
    }
}

private fun ComposeContentTestRule.setStackChanScreen(
    state: MainUiState,
    current: () -> MainUiState = { state },
    start: () -> Unit = {},
    finish: () -> Unit = {},
    onStop: () -> Unit = {},
    onRetry: () -> Unit = {},
    onSelect: (ConversationAudioMode) -> Unit = {},
    onFinishSetup: (ConversationAudioMode) -> Unit = {},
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
                onStopConversation = onStop,
                onStartPushToTalk = start,
                onStopPushToTalk = finish,
                onRetryUsbConnection = {},
                onFinishSetup = onFinishSetup,
                onRetryStartup = onRetry,
                onAudioModeSelected = onSelect,
                onDismissError = {},
            )
        }
    }
}
