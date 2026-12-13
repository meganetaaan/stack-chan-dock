package jp.stackchan.localvoicepoc.ui

import android.app.Application
import android.graphics.Bitmap
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.core.view.drawToBitmap
import jp.stackchan.localvoicepoc.SdkBootstrap
import jp.stackchan.localvoicepoc.audio.ConversationAudioMode
import jp.stackchan.localvoicepoc.conversation.ConversationPhase
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Render the app entry point with fixed inputs and no microphone, downloads or AI runtime. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "ja-rJP-w390dp-h844dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StackChanSnapshotTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private data class Scene(
        val state: MainUiState,
        val dark: Boolean = false,
        val fontScale: Float = 1f,
    )

    @Test
    fun renderCompanionScreens() = render(compact = false)

    @Test
    @Config(qualifiers = "ja-rJP-w320dp-h568dp-xhdpi")
    fun renderCompactScreens() = render(compact = true)

    private fun render(compact: Boolean) {
        val setup = MainUiState(
            startupStatus = AppStartupStatus.SETUP_REQUIRED,
            sdkStatus = SdkBootstrap.Status.Ready,
            piperAarPresent = true,
        )
        val prepared = setup.copy(
            modelsReady = true, piperLoaded = true, piperModelPresent = true,
            piperConfigPresent = true, piperDictionaryPresent = true,
        )
        val dock = prepared.copy(startupStatus = AppStartupStatus.READY)
        val phone = dock.copy(audioMode = ConversationAudioMode.PHONE, microphoneGranted = true)
        val scene = mutableStateOf(Scene(setup))
        compose.setContent {
            val current = scene.value
            key(current) {
                val density = Density(LocalDensity.current.density, current.fontScale)
                CompositionLocalProvider(LocalDensity provides density) {
                    StackChanTheme(darkTheme = current.dark) {
                        StackChanScreen(
                            state = current.state,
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
                            onStopConversation = {},
                            onStartPushToTalk = {},
                            onStopPushToTalk = {},
                            onRetryUsbConnection = {},
                            onFinishSetup = {},
                            onRetryStartup = {},
                            onDismissError = {},
                        )
                    }
                }
            }
        }
        fun capture(name: String, next: Scene) {
            compose.runOnIdle { scene.value = next }
            compose.waitForIdle()
            if (name == "settings") {
                compose.onNodeWithContentDescription("設定").assertIsDisplayed().performClick()
            }
            compose.mainClock.advanceTimeBy(500)
            // Robolectric does not deliver the hardware frame callback used by captureToImage.
            val bitmap = compose.runOnIdle {
                compose.activity.findViewById<View>(android.R.id.content).drawToBitmap()
            }
            val output = File(requireNotNull(System.getProperty("uiSnapshots.dir")))
            val folder = if (compact) output.resolve("compact") else output
            folder.mkdirs()
            File(folder, "$name.png").outputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            check(pixels.any { it != pixels.first() }) { "Blank snapshot: $name" }
        }
        capture("startup-error", Scene(setup.copy(
            startupStatus = AppStartupStatus.FAILED,
            startupMessage = "保存したデータを読み込めませんでした",
        )))
        capture("setup", Scene(setup))
        capture("preparing", Scene(setup.copy(
            modelSetupRunning = true,
            modelProgress = setup.modelProgress + (jp.stackchan.localvoicepoc.model.ModelComponent.LLM to ComponentProgress("取得中", .46f)),
        )))
        capture("voice", Scene(setup.copy(modelsReady = true)))
        capture("device", Scene(prepared))
        capture("disconnected", Scene(dock))
        capture("permission", Scene(phone.copy(microphoneGranted = false, microphoneDenied = true)))
        capture("phone", Scene(phone))
        capture("large-type", Scene(phone, fontScale = 1.5f))
        capture("listening", Scene(phone.copy(automaticMode = true, phase = ConversationPhase.LISTENING), dark = true))
        capture("recording", Scene(phone.copy(phase = ConversationPhase.RECORDING, audioLevel = .62f)))
        capture("thinking", Scene(phone.copy(phase = ConversationPhase.THINKING)))
        capture("speaking", Scene(phone.copy(phase = ConversationPhase.SPEAKING)))
        capture("conversation", Scene(dock.copy(
            usbStatus = UsbConnectionStatus.READY,
            messages = listOf(
                ChatMessage(ChatMessage.Role.USER, "おはよう。今日は何して遊ぼうか？"),
                ChatMessage(ChatMessage.Role.ASSISTANT, "おはよう！ しりとりしようよ。ぼくからね、りんご！"),
            ),
        )))
        capture("settings", Scene(phone))
    }
}
