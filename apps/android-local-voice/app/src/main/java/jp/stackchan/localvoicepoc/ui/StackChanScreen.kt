package jp.stackchan.localvoicepoc.ui

import androidx.activity.compose.BackHandler
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.rotate
import androidx.compose.material3.Surface
import androidx.compose.material3.RadioButton
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import jp.stackchan.localvoicepoc.audio.ConversationAudioMode
import android.content.Intent
import androidx.core.net.toUri
import android.provider.Settings
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.tooling.preview.Preview
import com.composables.icons.lucide.R as LucideR
import jp.stackchan.localvoicepoc.SdkBootstrap
import jp.stackchan.localvoicepoc.conversation.ConversationPhase
import jp.stackchan.localvoicepoc.model.GemmaModelManifest
import jp.stackchan.localvoicepoc.model.GemmaModelSpec
import jp.stackchan.localvoicepoc.model.ModelComponent
import jp.stackchan.localvoicepoc.mcp.McpProfile
import jp.stackchan.localvoicepoc.mcp.McpProfileValidation
import jp.stackchan.localvoicepoc.piper.PiperAssetLinks
import java.util.Locale
import jp.stackchan.localvoicepoc.voicevox.TtsBackend
import jp.stackchan.localvoicepoc.voicevox.VoicevoxAssets

private enum class AppPage { CONVERSATION, SETTINGS }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StackChanScreen(
    state: MainUiState,
    onGemmaModelSelected: (String) -> Unit,
    onPrepareModels: () -> Unit,
    onPickPiperModel: () -> Unit,
    onPickPiperConfig: () -> Unit,
    onPickDictionary: () -> Unit,
    onPrepareRecommendedPiper: () -> Unit,
    onConfirmRecommendedPiperTerms: () -> Unit,
    onDismissRecommendedPiperTerms: () -> Unit,
    onLoadPiper: () -> Unit,
    onAutomaticModeChanged: (Boolean) -> Unit,
    onStartAutomatic: () -> Unit,
    onStopConversation: () -> Unit,
    onStartPushToTalk: () -> Unit,
    onStopPushToTalk: () -> Unit,
    onRetryUsbConnection: () -> Unit,
    onSaveMcpProfile: (McpProfile, String?) -> Unit = { _, _ -> },
    onDeleteMcpProfile: (String) -> Unit = {},
    onResolveMcpApproval: (Boolean) -> Unit = {},
    onFinishSetup: (ConversationAudioMode) -> Unit,
    onRetryStartup: () -> Unit,
    onDismissError: () -> Unit,
    onImportReferenceEncoder: () -> Unit = {},
    onCreateReferenceVoice: (String) -> Unit = {},
    onSelectReferenceVoice: (String?) -> Unit = {},
    onCancelReferenceVoice: () -> Unit = {},
    onOpenReferenceRecording: () -> Unit = {},
    onCloseReferenceRecording: () -> Unit = {},
    onStartReferenceRecording: () -> Unit = {},
    onStopReferenceRecording: () -> Unit = {},
    onPlayReferenceRecording: (String?) -> Unit = {},
    onStopReferencePlayback: () -> Unit = {},
    onNameReferenceRecording: (String) -> Unit = {},
    onSaveReferenceRecording: () -> Unit = {},
    onRequestDeleteReferenceRecording: (String) -> Unit = {},
    onCancelDeleteReferenceRecording: () -> Unit = {},
    onConfirmDeleteReferenceRecording: () -> Unit = {},
    onAudioModeSelected: (ConversationAudioMode) -> Unit = {},
    onTtsBackendSelected: (TtsBackend) -> Unit = {},
    onConnectIrodori: (String, String) -> Unit = { _, _ -> },
    onImportIrodoriLocal: () -> Unit = {},
    onPrepareVoicevox: () -> Unit = {},
    onPrepareSano: () -> Unit = {},
    onPreparePocketPresets: () -> Unit = {},
    onPreviewPocketVoice: (String?) -> Unit = {},
    onRemovePocketPreset: (String) -> Unit = {},
    onPreparePocket: () -> Unit = {},
    onPickPocketAsset: () -> Unit = {},
    onPickSanoAsset: () -> Unit = {},
    onConfirmVoicevoxTerms: () -> Unit = {},
    onConfirmSanoTerms: () -> Unit = {},
    onConfirmPocketTerms: () -> Unit = {},
    onDismissPocketTerms: () -> Unit = {},
    onDismissSanoTerms: () -> Unit = {},
    onDismissVoicevoxTerms: () -> Unit = {},
    onPreviewVoice: () -> Unit = {},
    onStopVoicePreview: () -> Unit = {},
    onDiagnoseVoicevox: () -> Unit = {},
    onConversationPageVisible: (Boolean) -> Unit = {},
    onPickPttModel: () -> Unit = {},
    onSelectPttRecognizer: (Boolean) -> Unit = {},
    onSelectCausalGemmaPtt: (Boolean) -> Unit = {},
    onPrepareCausalGemma: () -> Unit = {},
) {
    var page by rememberSaveable { mutableStateOf(AppPage.CONVERSATION) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.error, state.startupStatus, page) {
        if (page != AppPage.SETTINGS && state.startupStatus != AppStartupStatus.READY) return@LaunchedEffect
        val message = state.error ?: return@LaunchedEffect
        val feedback = when {
            page == AppPage.SETTINGS || message.startsWith("ほかの音声") ||
                message.startsWith("マイク") || message.startsWith("録音") -> message
            state.audioMode == ConversationAudioMode.DOCK && state.usbStatus != UsbConnectionStatus.READY ->
                "USB接続を確認するか、スマホに切り替えてください"
            !state.assetsReady -> "設定で会話データと声の準備を確認してください"
            else -> "会話が途切れました。もう一度話しかけてください"
        }
        snackbarHostState.showSnackbar(feedback)
        onDismissError()
    }

    val leaveSettings = {
        if (state.ttsPreviewRunning || state.voicevoxDiagnosticRunning) onStopVoicePreview()
        page = AppPage.CONVERSATION
    }
    BackHandler(enabled = page == AppPage.SETTINGS && !state.referenceRecording.open, onBack = leaveSettings)
    if (state.referenceRecording.open) {
        val context = LocalContext.current
        jp.stackchan.localvoicepoc.recording.ReferenceRecordingScreen(state.referenceRecording,state.microphoneGranted,
            onCloseReferenceRecording,onStartReferenceRecording,onStopReferenceRecording,onPlayReferenceRecording,
            onStopReferencePlayback,onNameReferenceRecording,onSaveReferenceRecording,
            microphoneDenied=state.microphoneDenied,
            onOpenPermissionSettings={context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,"package:${context.packageName}".toUri()))},
            snackbarHostState=snackbarHostState,
            voices=state.pocketVoices,canManageVoices=state.canManageReferenceVoices,
            pocketReady=state.ttsBackend==TtsBackend.POCKET&&state.pocketLoaded,
            onImportEncoder=onImportReferenceEncoder,onCreateVoice=onCreateReferenceVoice,
            onSelectVoice=onSelectReferenceVoice,onCancelVoice=onCancelReferenceVoice,
            onRequestDelete=onRequestDeleteReferenceRecording,onCancelDelete=onCancelDeleteReferenceRecording,
            onConfirmDelete=onConfirmDeleteReferenceRecording)
    } else if (page == AppPage.SETTINGS) {
        SettingsScreen(
            state = state,
            onBack = leaveSettings,
            onRetryStartup = onRetryStartup,
            onOpenReferenceRecording = onOpenReferenceRecording,
            onGemmaModelSelected = onGemmaModelSelected,
            onPrepareModels = onPrepareModels,
            onPickPttModel = onPickPttModel,
            onSelectPttRecognizer = onSelectPttRecognizer,
            onSelectCausalGemmaPtt = onSelectCausalGemmaPtt,
            onPrepareCausalGemma = onPrepareCausalGemma,
            onPickPiperModel = onPickPiperModel,
            onPickPiperConfig = onPickPiperConfig,
            onPickDictionary = onPickDictionary,
            onPrepareRecommendedPiper = onPrepareRecommendedPiper,
            onLoadPiper = onLoadPiper,
            onRetryUsbConnection = onRetryUsbConnection,
            onSaveMcpProfile = onSaveMcpProfile,
            onDeleteMcpProfile = onDeleteMcpProfile,
            snackbarHostState = snackbarHostState,
            onTtsBackendSelected = onTtsBackendSelected,
            onConnectIrodori = onConnectIrodori,
            onImportIrodoriLocal = onImportIrodoriLocal,
            onPrepareVoicevox = onPrepareVoicevox,
            onPrepareSano = onPrepareSano,
            onPreparePocketPresets = onPreparePocketPresets,
            onPreviewPocketVoice = onPreviewPocketVoice,
            onRemovePocketPreset = onRemovePocketPreset,
            onImportReferenceEncoder = onImportReferenceEncoder,
            onSelectReferenceVoice = onSelectReferenceVoice,
            onCancelReferenceVoice = onCancelReferenceVoice,
            onPreparePocket = onPreparePocket,
            onPickPocketAsset = onPickPocketAsset,
            onPickSanoAsset = onPickSanoAsset,
            onPreviewVoice = onPreviewVoice,
            onStopVoicePreview = onStopVoicePreview,
            onDiagnoseVoicevox = onDiagnoseVoicevox,
        )
    } else if (state.startupStatus == AppStartupStatus.CHECKING || state.startupStatus == AppStartupStatus.RESTORING) {
        StartupScreen(state)
    } else if (state.startupStatus == AppStartupStatus.FAILED && !state.assetsReady) {
        StartupFailureScreen(state, onRetryStartup) { page = AppPage.SETTINGS }
    } else if (state.startupStatus != AppStartupStatus.READY) {
        SetupScreen(
            state = state,
            onPrepareModels = onPrepareModels,
            onPrepareRecommendedPiper = onPrepareRecommendedPiper,
            onLoadPiper = onLoadPiper,
            onRetryUsbConnection = onRetryUsbConnection,
            onFinishSetup = onFinishSetup,
            onOpenSettings = { page = AppPage.SETTINGS },
        )
    } else {
        DisposableEffect(Unit) {
            onConversationPageVisible(true)
            onDispose { onConversationPageVisible(false) }
        }
        ConversationScreen(
            state = state,
            onAudioModeSelected = onAudioModeSelected,
            onOpenSettings = {
                onConversationPageVisible(false)
                page = AppPage.SETTINGS
            },
            onAutomaticModeChanged = onAutomaticModeChanged,
            onStartAutomatic = onStartAutomatic,
            onStopConversation = onStopConversation,
            onStartPushToTalk = onStartPushToTalk,
            onStopPushToTalk = onStopPushToTalk,
            onRetryUsbConnection = onRetryUsbConnection,
            snackbarHostState = snackbarHostState,
        )
    }

    if (state.pocketTermsConfirmationRequired) {
        jp.stackchan.localvoicepoc.pocket.PocketTermsDialog(onConfirmPocketTerms, onDismissPocketTerms)
    }
    if (state.sanoTermsConfirmationRequired) {
        jp.stackchan.localvoicepoc.sano.SanoTermsDialog(onConfirmSanoTerms, onDismissSanoTerms)
    }
    if (state.voicevoxTermsConfirmationRequired) {
        val uriHandler = LocalUriHandler.current
        AlertDialog(
            onDismissRequest = onDismissVoicevoxTerms,
            title = { Text("VOICEVOX:ずんだもん の利用規約") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("音声の利用・公開には VOICEVOX:ずんだもん のクレジットが必要です。モデル・runtime・音源の規約を確認してください。")
                    listOf("モデル規約" to VoicevoxAssets.MODEL_TERMS, "runtime規約" to VoicevoxAssets.RUNTIME_TERMS,
                        "ずんだもん音源規約" to VoicevoxAssets.CHARACTER_TERMS).forEach { (label, url) ->
                        TextButton(onClick = { uriHandler.openUri(url) }) { Text(label) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = onConfirmVoicevoxTerms) { Text("同意して準備") } },
            dismissButton = { TextButton(onClick = onDismissVoicevoxTerms) { Text("キャンセル") } },
        )
    }
    if (state.piperTermsConfirmationRequired) {
        PiperTermsDialog(
            onConfirm = onConfirmRecommendedPiperTerms,
            onDismiss = onDismissRecommendedPiperTerms,
        )
    }
    state.mcpApprovalRequest?.let { request ->
        AlertDialog(
            onDismissRequest = { onResolveMcpApproval(false) },
            title = { Text("MCPツールを実行しますか？") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("接続先: ${request.serverLabel}")
                    Text("ツール: ${request.toolName}")
                    Text(request.arguments.toString(), style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { Button(onClick = { onResolveMcpApproval(true) }) { Text("実行") } },
            dismissButton = { TextButton(onClick = { onResolveMcpApproval(false) }) { Text("拒否") } },
        )
    }
}

@Composable
private fun StartupScreen(state: MainUiState) {
    SetupPage {
        SetupTitle("ｽﾀｯｸﾁｬﾝ", state.startupMessage)
        if (state.startupStatus == AppStartupStatus.RESTORING) {
            LinearProgressIndicator(progress = { restoreProgress(state) }, modifier = Modifier.fillMaxWidth())
        } else {
            CircularProgressIndicator(modifier = Modifier.size(32.dp), strokeWidth = 3.dp)
        }
    }
}

@Composable
private fun StartupFailureScreen(state: MainUiState, onRetry: () -> Unit, onOpenSettings: () -> Unit) {
    SetupPage {
        SetupTitle(state.startupMessage, "ほかのアプリを閉じて、もう一度お試しください。")
        Button(onClick = onRetry, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
            Text("もう一度試す")
        }
        if (state.sdkStatus is SdkBootstrap.Status.Ready) {
            TextButton(onClick = onOpenSettings) { Text("設定でデータを確認") }
        }
    }
}

@Composable
private fun SetupPage(content: @Composable () -> Unit) {
    Scaffold { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            item {
                Column(
                    modifier = Modifier.widthIn(max = 496.dp).fillMaxWidth().padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    StackChanFace(112.dp)
                    content()
                }
            }
        }
    }
}

@Composable
private fun SetupTitle(title: String, description: String) {
    Text(
        title,
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
    )
    Text(
        description,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
    )
}

@Composable
private fun SetupScreen(
    state: MainUiState,
    onPrepareModels: () -> Unit,
    onPrepareRecommendedPiper: () -> Unit,
    onLoadPiper: () -> Unit,
    onRetryUsbConnection: () -> Unit,
    onFinishSetup: (ConversationAudioMode) -> Unit,
    onOpenSettings: () -> Unit,
) {
    // Reset scroll position for each step on small screens.
    androidx.compose.runtime.key(state.setupStep) {
        SetupPage {
            Text(
                "はじめの準備　${state.setupStep.ordinal + 1} / ${SetupStep.entries.size}",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            if (state.error != null) {
                Text(
                    state.setupErrorMessage(),
                    modifier = Modifier.fillMaxWidth()
                        .background(MaterialTheme.colorScheme.errorContainer, MaterialTheme.shapes.medium)
                        .padding(16.dp),
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            when (state.setupStep) {
                SetupStep.MODEL -> ModelSetupStep(state, onPrepareModels, onOpenSettings)
                SetupStep.VOICE -> VoiceSetupStep(state, onPrepareRecommendedPiper, onLoadPiper, onOpenSettings)
                SetupStep.DEVICE -> DeviceSetupStep(state, onRetryUsbConnection, onFinishSetup)
            }
        }
    }
}

@Composable
private fun ModelSetupStep(state: MainUiState, onPrepareModels: () -> Unit, onOpenSettings: () -> Unit) {
    val model = state.selectedGemmaModel
    SetupTitle("ｽﾀｯｸﾁｬﾝと話そう", "声を聞いて返事をするためのデータを、スマホに保存します。")
    if (state.modelSetupRunning) {
        val speech = state.modelProgress.getValue(ModelComponent.STT)
        val listening = speech != ComponentProgress()
        val progress = if (listening) speech else state.modelProgress.getValue(ModelComponent.LLM)
        SetupProgress(if (listening) "声を聞く準備" else "返事を考える準備", progress.fraction)
    } else {
        val freeSpace = if (model == GemmaModelManifest.E4B) "4.3" else "3.5"
        Text(
            "初回は約${formatModelSize(model.expectedBytes)}の会話データと音声認識データを取得します。Wi-Fi接続と${freeSpace}GB以上の空き容量をおすすめします。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(
            onClick = onPrepareModels,
            enabled = state.canStartModelMutation,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        ) {
            Text(if (state.error == null) "会話の準備を始める" else "もう一度試す")
        }
        GemmaInformationLinks(model)
        TextButton(onClick = onOpenSettings) { Text("設定で別のモデルを選ぶ") }
    }
}

@Composable
private fun SetupProgress(label: String, fraction: Float) {
    if (fraction > 0f && fraction < 1f) {
        Text("$label　${(fraction * 100).toInt()}%", style = MaterialTheme.typography.titleMedium)
        LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
    } else {
        Text("${label}をしています", style = MaterialTheme.typography.titleMedium)
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun VoiceSetupStep(
    state: MainUiState,
    onPrepareRecommendedPiper: () -> Unit,
    onLoadPiper: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val saved = state.piperModelPresent && state.piperConfigPresent && state.piperDictionaryPresent
    val recommended = state.selectedPiperRuntimeAvailable
    SetupTitle(
        "ｽﾀｯｸﾁｬﾝの声",
        when {
            !recommended -> "設定から使いたい声を選び、準備してください。"
            saved -> "保存した声を読み込みます。声は後から変更できます。"
            else -> "まずは「つくよみちゃん」の声で話してみましょう。声は後から変更できます。"
        },
    )
    if (state.piperBusy || state.voicevoxBusy || state.sanoBusy || state.pocketBusy) {
        SetupProgress("声の準備", state.voiceProgress.fraction)
    } else if (recommended) {
        if (!saved) Text("ダウンロード 約72MB ・ 空き容量 約320MB", style = MaterialTheme.typography.bodyMedium)
        Button(
            onClick = if (saved) onLoadPiper else onPrepareRecommendedPiper,
            enabled = state.canPreparePiper,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        ) {
            Text(if (saved) "保存した声を使う" else "声を準備する")
        }
        TextButton(onClick = onOpenSettings) { Text("設定で別の声を選ぶ") }
    } else {
        Button(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
            Text("声の設定を開く")
        }
    }
}

@Composable
private fun DeviceSetupStep(
    state: MainUiState,
    onRetryUsbConnection: () -> Unit,
    onFinishSetup: (ConversationAudioMode) -> Unit,
) {
    SetupTitle(
        "どちらで話しますか？",
        when (state.usbStatus) {
            UsbConnectionStatus.DISCONNECTED -> "スマホだけでも話せます。ｽﾀｯｸﾁｬﾝを使うときはUSBケーブルでつないでください。"
            UsbConnectionStatus.PERMISSION_PENDING -> "ｽﾀｯｸﾁｬﾝを使うには、USB接続を許可してください。"
            UsbConnectionStatus.CONNECTING -> "ｽﾀｯｸﾁｬﾝにつないでいます。"
            UsbConnectionStatus.READY -> "ｽﾀｯｸﾁｬﾝにつながりました。使うマイクは後から切り替えられます。"
            UsbConnectionStatus.ERROR -> "接続できませんでした。データ転送用のUSBケーブルでつなぎ直してください。"
        },
    )
    if (state.audioTransition) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        Text("マイクを切り替えています")
        return
    }
    val button = Modifier.fillMaxWidth().heightIn(min = 56.dp)
    val usePhone = { onFinishSetup(ConversationAudioMode.PHONE) }
    val phoneAvailable = state.canFinishSetup(ConversationAudioMode.PHONE)
    if (state.usbStatus == UsbConnectionStatus.READY) {
        Button(
            onClick = { onFinishSetup(ConversationAudioMode.DOCK) },
            enabled = state.canFinishSetup(ConversationAudioMode.DOCK),
            modifier = button,
        ) { Text("ｽﾀｯｸﾁｬﾝと話す") }
        OutlinedButton(onClick = usePhone, enabled = phoneAvailable, modifier = button) { Text("スマホだけで話す") }
    } else {
        Button(onClick = usePhone, enabled = phoneAvailable, modifier = button) { Text("スマホだけで話す") }
        if (state.usbStatus == UsbConnectionStatus.DISCONNECTED || state.usbStatus == UsbConnectionStatus.ERROR) {
            OutlinedButton(onClick = onRetryUsbConnection, modifier = button) { Text("USB接続をやり直す") }
        }
    }
    if (!state.microphoneGranted) {
        Text("スマホのマイクは次の画面で許可できます。", style = MaterialTheme.typography.bodySmall)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsScreen(
    state: MainUiState,
    onPickPttModel: () -> Unit,
    onSelectPttRecognizer: (Boolean) -> Unit,
    onSelectCausalGemmaPtt: (Boolean) -> Unit,
    onPrepareCausalGemma: () -> Unit,
    onBack: () -> Unit,
    onImportReferenceEncoder: () -> Unit = {},
    onCreateReferenceVoice: (String) -> Unit = {},
    onSelectReferenceVoice: (String?) -> Unit = {},
    onCancelReferenceVoice: () -> Unit = {},
    onOpenReferenceRecording: () -> Unit = {},
    onRetryStartup: () -> Unit = {},
    onGemmaModelSelected: (String) -> Unit,
    onPrepareModels: () -> Unit,
    onPickPiperModel: () -> Unit,
    onPickPiperConfig: () -> Unit,
    onPickDictionary: () -> Unit,
    onPrepareRecommendedPiper: () -> Unit,
    onLoadPiper: () -> Unit,
    onRetryUsbConnection: () -> Unit,
    onSaveMcpProfile: (McpProfile, String?) -> Unit,
    onDeleteMcpProfile: (String) -> Unit,
    snackbarHostState: SnackbarHostState,
    onTtsBackendSelected: (TtsBackend) -> Unit,
    onConnectIrodori: (String, String) -> Unit,
    onImportIrodoriLocal: () -> Unit,
    onPrepareVoicevox: () -> Unit,
    onPrepareSano: () -> Unit,
    onPreparePocketPresets: () -> Unit,
    onPreviewPocketVoice: (String?) -> Unit,
    onRemovePocketPreset: (String) -> Unit,
    onPreparePocket: () -> Unit,
    onPickPocketAsset: () -> Unit,
    onPickSanoAsset: () -> Unit,
    onPreviewVoice: () -> Unit,
    onStopVoicePreview: () -> Unit,
    onDiagnoseVoicevox: () -> Unit,
) {
    var showManualVoice by rememberSaveable { mutableStateOf(false) }
    var editingMcpProfile by remember { mutableStateOf<McpProfile?>(null) }
    var deletingMcpProfile by remember { mutableStateOf<McpProfile?>(null) }
    var showMcpEditor by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("設定") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        LucideIcon(LucideR.drawable.lucide_ic_chevron_left, "戻る")
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (state.startupStatus == AppStartupStatus.FAILED) {
                item("startup") {
                    if (state.sdkStatus is SdkBootstrap.Status.Ready) {
                        OutlinedButton(onClick = onRetryStartup, enabled = state.canStartModelMutation) {
                            Text("準備をやり直す")
                        }
                    } else {
                        Text("アプリを閉じて、もう一度開いてください")
                    }
                }
            }
            item("voice") {
                SettingsSection(
                    title = "ｽﾀｯｸﾁｬﾝの声",
                    icon = LucideR.drawable.lucide_ic_volume_2,
                    summary = if (state.voiceReady) state.ttsBackend.displayName else "声を選んで準備しましょう",
                    initiallyExpanded = true,
                ) {
                    TtsSelector(state, onTtsBackendSelected)
                    if (state.voiceReady || state.ttsPreviewRunning) {
                        TtsPreviewControls(state, onPreviewVoice, onStopVoicePreview)
                    }
                    when (state.ttsBackend) {
                        TtsBackend.IRODORI -> IrodoriSetup(state, onConnectIrodori)
                        TtsBackend.IRODORI_LOCAL -> {
                            Text("スマホだけで合成します。最初にDeNA 2ステップのQ8モデル（約1.76 GB）が必要です。")
                            Button(enabled = state.canStartModelMutation, onClick = onImportIrodoriLocal) {
                                Text(if (state.irodoriLocalBusy) "準備中" else "Irodoriモデルを取り込む")
                            }
                        }
                        TtsBackend.VOICEVOX -> VoicevoxSetup(state, onPrepareVoicevox)
                        TtsBackend.POCKET -> jp.stackchan.localvoicepoc.pocket.PocketSetup(
                            state, onPreparePocket, onPickPocketAsset, onImportReferenceEncoder,
                            onPreparePocketPresets, onSelectReferenceVoice, onPreviewPocketVoice,
                            onRemovePocketPreset, onCancelReferenceVoice,
                        )
                        TtsBackend.SANO -> jp.stackchan.localvoicepoc.sano.SanoSetup(state, onPrepareSano, onPickSanoAsset)
                        TtsBackend.PIPER, TtsBackend.PIPER2 -> {
                            if (state.piperBusy || !state.piperLoaded) {
                                if (state.selectedPiperRuntimeAvailable) {
                                    if (state.piperBusy) {
                                        ModelProgressLine("声を準備中", state.piperProgress)
                                    } else {
                                        Button(
                                            modifier = Modifier.fillMaxWidth(),
                                            enabled = state.canPreparePiper,
                                            onClick = onPrepareRecommendedPiper,
                                        ) { Text("おすすめの声を準備") }
                                    }
                                } else {
                                    Text("この声は利用できません。ほかの声を選んでください。")
                                }
                            }
                            PiperCredit()
                        }
                    }
                }
            }
            item("recording") {
                SettingsRow(
                    title = "自分の声を録音",
                    icon = LucideR.drawable.lucide_ic_mic,
                    summary = "このスマホで録音・試聴・削除できます",
                    enabled = state.canChangeAudioMode,
                    onClick = onOpenReferenceRecording,
                )
            }
            item("model") {
                SettingsSection(
                    title = "会話の設定",
                    icon = LucideR.drawable.lucide_ic_message_circle,
                    summary = if (state.modelsReady) modelPurpose(state.selectedGemmaModel) else "会話に必要なデータを準備",
                    initiallyExpanded = !state.modelsReady,
                ) {
                    GemmaModelSelector(state.selectedGemmaModel, state.canStartModelMutation, onGemmaModelSelected)
                    if (!state.modelsReady || state.modelSetupRunning) {
                        ModelProgressLine("会話", state.modelProgress.getValue(ModelComponent.LLM))
                        ModelProgressLine("聞き取り", state.modelProgress.getValue(ModelComponent.STT))
                    }
                    Button(
                        modifier = Modifier.fillMaxWidth(),
                        enabled = state.canStartModelMutation,
                        onClick = onPrepareModels,
                    ) { Text(if (state.modelsReady) "データを再確認" else "会話のデータを準備") }
                    GemmaInformationLinks(state.selectedGemmaModel)
                }
            }
            item("ptt") {
                SettingsSection(
                    title = "押して話すときの音声認識",
                    icon = LucideR.drawable.lucide_ic_mic,
                    summary = if (state.causalGemmaPtt) "録音中から端末内のGemmaに入力" else if (state.voskEnabled) "録音中から認識（Vosk）" else "録音後に認識（Whisper）",
                ) {
                    StatusRow("認識方式", if (state.causalGemmaPtt) "Gemma 4 E2B（逐次・実験）" else if (state.voskEnabled) "Vosk 日本語（逐次）" else "Whisper（一括）")
                    if (state.causalGemmaAvailable) {
                        OutlinedButton(
                            enabled = state.canStartModelMutation,
                            onClick = { onSelectCausalGemmaPtt(!state.causalGemmaPtt) },
                        ) {
                            Text(if (state.causalGemmaPtt) "Gemmaの使用をやめる" else "Gemmaの逐次入力を使う")
                        }
                    }
                    if (state.causalGemmaPtt) {
                        Text(state.causalGemmaStatus.ifBlank { "Gemmaの状態を確認中" })
                        Text("押して話すときだけ有効です。この方式ではMCPツールと会話履歴を使いません。")
                        if (!state.causalGemmaReady && !state.causalGemmaBusy) {
                            Text("初回のみ、モデルの取得に約3.4 GBの通信が必要です。")
                            OutlinedButton(enabled = state.canStartModelMutation, onClick = onPrepareCausalGemma) {
                                Text("モデルを準備してGemmaを起動")
                            }
                        }
                    }
                    if (state.voskInstalled) {
                        OutlinedButton(
                            enabled = state.canStartModelMutation,
                            onClick = { onSelectPttRecognizer(state.causalGemmaPtt || !state.voskEnabled) },
                        ) { Text(if (state.voskEnabled && !state.causalGemmaPtt) "Whisper に戻す" else "Vosk を使う") }
                    } else {
                        val links = LocalUriHandler.current
                        Text("録音中から認識します。公式の日本語モデル（約 50 MB、Apache 2.0）を取り込むと使えます。")
                        TextButton(onClick = {
                            links.openUri("https://alphacephei.com/vosk/models/${jp.stackchan.localvoicepoc.speech.PttModel.NAME}.zip")
                        }) { Text("公式 ZIP をダウンロード") }
                        OutlinedButton(enabled = state.canStartModelMutation, onClick = onPickPttModel) {
                            Text("日本語 ZIP を取り込む")
                        }
                    }
                }
            }
            item("usb") {
                SettingsSection(
                    title = "ｽﾀｯｸﾁｬﾝの接続",
                    icon = LucideR.drawable.lucide_ic_usb,
                    summary = if (state.usbStatus == UsbConnectionStatus.READY) "USBで接続済み" else "USBでつなぐ",
                ) {
                    Text("データ通信に対応したUSBケーブルで、スマホとCoreS3をつないでください。")
                    ConnectionStatus(state)
                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth(),
                        enabled = state.usbStatus != UsbConnectionStatus.CONNECTING &&
                            state.usbStatus != UsbConnectionStatus.PERMISSION_PENDING,
                        onClick = onRetryUsbConnection,
                    ) { Text("接続を再試行") }
                }
            }
            item("advanced") {
                SettingsSection(
                    title = "詳細設定",
                    icon = LucideR.drawable.lucide_ic_settings,
                    summary = "音声の管理と外部サービスの連携",
                ) {
                    if (state.ttsBackend.isPiper) {
                        if (state.piperLoaded) {
                            OutlinedButton(onClick = onPrepareRecommendedPiper, enabled = state.canPreparePiper) {
                                Text("おすすめの声を準備し直す")
                            }
                        }
                        TextButton(onClick = { showManualVoice = !showManualVoice }) {
                            Text(if (showManualVoice) "ファイルの取り込みを閉じる" else "音声ファイルを取り込む")
                        }
                        if (showManualVoice) {
                            PiperManualSettings(state, onPickPiperModel, onPickPiperConfig, onPickDictionary, onLoadPiper)
                        }
                    }
                    VoiceDiagnostics(state, onDiagnoseVoicevox, onStopVoicePreview)
                    HorizontalDivider()
                    Text("外部サービス連携（MCP）", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "ツールを使うと、実行に必要な情報が接続先に送信されます。信頼できる接続先だけを追加してください。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    state.mcpProfiles.forEach { profile ->
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(profile.displayName, fontWeight = FontWeight.SemiBold)
                            Text(profile.connectorId, style = MaterialTheme.typography.labelSmall)
                            Text(profile.serverUrl, style = MaterialTheme.typography.bodySmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = {
                                    editingMcpProfile = profile
                                    showMcpEditor = true
                                }) { Text("編集") }
                                TextButton(onClick = { deletingMcpProfile = profile }) {
                                    Text("削除", color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            editingMcpProfile = null
                            showMcpEditor = true
                        },
                    ) { Text("MCP接続先を追加") }
                }
            }
        }
    }
    deletingMcpProfile?.let { profile ->
        AlertDialog(
            onDismissRequest = { deletingMcpProfile = null },
            title = { Text("接続先を削除しますか？") },
            text = { Text("「${profile.displayName}」の設定と認証情報をこのスマホから削除します。") },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteMcpProfile(profile.connectorId)
                    deletingMcpProfile = null
                }) { Text("削除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deletingMcpProfile = null }) { Text("キャンセル") } },
        )
    }
    if (showMcpEditor) {
        McpProfileDialog(
            initial = editingMcpProfile,
            profiles = state.mcpProfiles,
            onDismiss = { showMcpEditor = false },
            onSave = { profile, token ->
                onSaveMcpProfile(profile, token)
                showMcpEditor = false
            },
        )
    }
}

@Composable
private fun McpProfileDialog(
    initial: McpProfile?,
    profiles: List<McpProfile>,
    onDismiss: () -> Unit,
    onSave: (McpProfile, String?) -> Unit,
) {
    var connectorId by remember(initial) { mutableStateOf(initial?.connectorId.orEmpty()) }
    var displayName by remember(initial) { mutableStateOf(initial?.displayName.orEmpty()) }
    var serverUrl by remember(initial) { mutableStateOf(initial?.serverUrl.orEmpty()) }
    var bearerToken by remember(initial) { mutableStateOf("") }
    var allowCleartext by remember(initial) { mutableStateOf(initial?.allowCleartext ?: false) }
    var forceApproval by remember(initial) { mutableStateOf(initial?.forceApproval ?: true) }
    val idError = when {
        connectorId.isEmpty() -> null
        !McpProfileValidation.validId(connectorId) -> "半角英数字、_、- を使ってください"
        initial == null && profiles.any { it.connectorId == connectorId } -> "この接続IDは使用中です"
        else -> null
    }
    val changingServer = initial?.hasBearerToken == true && initial.serverUrl != serverUrl.trim()
    val urlError = remember(serverUrl, allowCleartext) {
        if (serverUrl.isBlank()) null else McpProfileValidation.urlError(serverUrl.trim(), allowCleartext)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "MCP接続先を追加" else "MCP接続先を編集") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = connectorId,
                    onValueChange = { connectorId = it },
                    label = { Text("接続ID（英数字・_・-）") },
                    isError = idError != null,
                    singleLine = true,
                    enabled = initial == null,
                )
                idError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    label = { Text("表示名") },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = serverUrl,
                    onValueChange = { serverUrl = it },
                    label = { Text("Streamable HTTP URL") },
                    isError = urlError != null,
                    singleLine = true,
                )
                urlError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (changingServer) {
                    Text("接続先を変更すると、以前の認証情報は消えます。必要なら新しいトークンを入力してください。")
                }
                OutlinedTextField(
                    value = bearerToken,
                    visualTransformation = PasswordVisualTransformation(),
                    onValueChange = { bearerToken = it },
                    label = { Text(if (initial?.hasBearerToken == true && !changingServer) "Bearer token（空欄なら維持）" else "Bearer token") },
                    singleLine = true,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = allowCleartext, onCheckedChange = { allowCleartext = it })
                    Text("HTTP平文通信を許可")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = forceApproval, onCheckedChange = { forceApproval = it })
                    Text("実行時に常に確認")
                }
            }
        },
        confirmButton = {
            Button(
                enabled = connectorId.isNotBlank() && displayName.isNotBlank() && serverUrl.isNotBlank() &&
                    idError == null && urlError == null,
                onClick = {
                    onSave(
                        McpProfile(
                            connectorId = connectorId,
                            displayName = displayName,
                            serverUrl = serverUrl.trim(),
                            allowCleartext = allowCleartext,
                            forceApproval = forceApproval,
                            hasBearerToken = initial?.hasBearerToken ?: false,
                        ),
                        if (changingServer && bearerToken.isBlank()) "" else bearerToken.takeIf { it.isNotBlank() },
                    )
                },
            ) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("キャンセル") } },
    )
}

@Composable
private fun PiperManualSettings(
    state: MainUiState,
    onPickPiperModel: () -> Unit,
    onPickPiperConfig: () -> Unit,
    onPickDictionary: () -> Unit,
    onLoadPiper: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        StatusRow("ONNX", presenceLabel(state.piperModelPresent))
        StatusRow("JSON", presenceLabel(state.piperConfigPresent))
        StatusRow("OpenJTalk辞書", presenceLabel(state.piperDictionaryPresent))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                modifier = Modifier.weight(1f),
                enabled = state.canStartModelMutation,
                onClick = onPickPiperModel,
            ) {
                Text("ONNX")
            }
            OutlinedButton(
                modifier = Modifier.weight(1f),
                enabled = state.canStartModelMutation,
                onClick = onPickPiperConfig,
            ) {
                Text("JSON")
            }
            OutlinedButton(
                modifier = Modifier.weight(1f),
                enabled = state.canStartModelMutation,
                onClick = onPickDictionary,
            ) {
                Text("辞書")
            }
        }
        Button(
            modifier = Modifier.fillMaxWidth(),
            enabled = state.canLoadPiper,
            onClick = onLoadPiper,
        ) { Text("取り込んだ音声を使う") }
    }
}

@Composable
private fun ConnectionStatus(state: MainUiState) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ConnectionDot(state.usbStatus)
            Spacer(Modifier.width(10.dp))
            Text(usbStatusLabel(state), fontWeight = FontWeight.SemiBold)
        }
        state.usbError?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun ConnectionDot(status: UsbConnectionStatus) {
    val color = when (status) {
        UsbConnectionStatus.READY -> Color(0xFF16835E)
        UsbConnectionStatus.PERMISSION_PENDING, UsbConnectionStatus.CONNECTING -> Color(0xFFC68516)
        UsbConnectionStatus.DISCONNECTED, UsbConnectionStatus.ERROR -> MaterialTheme.colorScheme.error
    }
    Box(
        modifier = Modifier
            .size(12.dp)
            .clip(CircleShape)
            .background(color)
            .semantics {
                contentDescription = when (status) {
                    UsbConnectionStatus.READY -> "USB接続済み"
                    UsbConnectionStatus.PERMISSION_PENDING -> "USB許可待ち"
                    UsbConnectionStatus.CONNECTING -> "USB接続中"
                    UsbConnectionStatus.DISCONNECTED -> "USB未接続"
                    UsbConnectionStatus.ERROR -> "USB通信エラー"
                }
            },
    )
}

@Composable
private fun SettingsSection(
    title: String,
    icon: Int,
    summary: String,
    initiallyExpanded: Boolean = false,
    content: @Composable () -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(initiallyExpanded) }
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column {
            SettingsRow(title, icon, if (expanded) null else summary, expanded = expanded) {
                expanded = !expanded
            }
            if (expanded) {
                Column(
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) { content() }
            }
        }
    }
}

@Composable
private fun SettingsRow(
    title: String,
    icon: Int,
    summary: String?,
    enabled: Boolean = true,
    expanded: Boolean? = null,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().semantics {
            if (expanded != null) stateDescription = if (expanded) "展開中" else "折りたたみ中"
        },
    ) {
        Row(
            Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LucideIcon(icon, null, Modifier.size(22.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                summary?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            LucideIcon(
                LucideR.drawable.lucide_ic_chevron_left,
                null,
                Modifier.size(18.dp).rotate(when (expanded) {
                    true -> 90f
                    false -> -90f
                    null -> 180f
                }),
            )
        }
    }
}

private fun modelPurpose(model: GemmaModelSpec): String = when (model) {
    GemmaModelManifest.E2B -> "速さを優先"
    GemmaModelManifest.E4B -> "会話の質を優先"
    else -> "日時やバッテリー残量も確認"
}

@Composable
private fun GemmaModelSelector(
    selected: GemmaModelSpec,
    enabled: Boolean,
    onSelected: (String) -> Unit,
) {
    Text("変更すると、データのダウンロードが必要になることがあります。", style = MaterialTheme.typography.bodySmall)
    Column(Modifier.selectableGroup()) {
        GemmaModelManifest.all.forEach { model ->
            SettingChoice(
                title = modelPurpose(model),
                subtitle = "${model.name} · ${formatModelSize(model.expectedBytes)}",
                selected = selected == model,
                enabled = enabled,
                onClick = { onSelected(model.id) },
            )
        }
    }
}

@Composable
private fun SettingChoice(title: String, subtitle: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RadioButton(selected = selected, enabled = enabled, onClick = null)
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ModelProgressLine(label: String, progress: ComponentProgress) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
            Text(
                progress.stage,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        LinearProgressIndicator(progress = { progress.fraction }, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun StatusRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(label, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun GemmaInformationLinks(model: GemmaModelSpec) {
    val uriHandler = LocalUriHandler.current
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        TextButton(onClick = { uriHandler.openUri(model.modelCardUrl) }) { Text("モデル情報") }
        TextButton(onClick = { uriHandler.openUri(model.licenseUrl) }) { Text("利用条件") }
    }
}

@Composable
private fun PiperCredit() {
    var showTerms by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { showTerms = true }) {
        Text("つくよみちゃんの利用条件")
    }
    if (showTerms) PiperTermsDialog(onConfirm = null, onDismiss = { showTerms = false })
}

@Composable
private fun PiperTermsDialog(onConfirm: (() -> Unit)?, onDismiss: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("推奨音声の利用条件") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(jp.stackchan.localvoicepoc.piper.PIPER_MODEL_CREDIT)
                TextButton(onClick = { uriHandler.openUri(PiperAssetLinks.MODEL_LICENSE_URL) }) {
                    LucideIcon(LucideR.drawable.lucide_ic_external_link, null)
                    Spacer(Modifier.width(6.dp))
                    Text("利用条件を開く")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm ?: onDismiss) {
                Text(if (onConfirm == null) "閉じる" else "確認して準備")
            }
        },
        dismissButton = {
            if (onConfirm != null) TextButton(onClick = onDismiss) { Text("キャンセル") }
        },
    )
}

@Composable
internal fun LucideIcon(resource: Int, description: String?, modifier: Modifier = Modifier) {
    Icon(
        painter = painterResource(resource),
        contentDescription = description,
        modifier = modifier.size(20.dp),
    )
}

private val MainUiState.voiceProgress: ComponentProgress
    get() = when (ttsBackend) {
        TtsBackend.VOICEVOX -> voicevoxProgress
        TtsBackend.SANO -> sanoProgress
        TtsBackend.POCKET -> pocketProgress
        else -> piperProgress
    }

private fun restoreProgress(state: MainUiState): Float {
    val model = state.modelProgress.values.map { it.fraction }.average().takeIf { it.isFinite() }?.toFloat() ?: 0f
    return if (state.modelsReady) (0.8f + state.voiceProgress.fraction * 0.2f) else model * 0.8f
}

private fun usbStatusLabel(state: MainUiState): String = when (state.usbStatus) {
    UsbConnectionStatus.DISCONNECTED -> "接続端末が見つかりません"
    UsbConnectionStatus.PERMISSION_PENDING -> "USBの利用許可を待っています"
    UsbConnectionStatus.CONNECTING -> "接続端末につないでいます"
    UsbConnectionStatus.READY -> "接続済み"
    UsbConnectionStatus.ERROR -> "USB通信でエラーが発生しました"
}

private fun formatModelSize(bytes: Long): String =
    String.format(Locale.ROOT, "%.2fGB", bytes / 1_000_000_000.0)

private fun presenceLabel(present: Boolean): String = if (present) "取込済み" else "未取込"

@Preview(name = "初回セットアップ", showBackground = true, widthDp = 360, heightDp = 800)
@Composable
private fun SetupPreview() {
    StackChanTheme {
        SetupScreen(
            state = MainUiState(
                startupStatus = AppStartupStatus.SETUP_REQUIRED,
                sdkStatus = SdkBootstrap.Status.Ready,
                piperAarPresent = true,
            ),
            onPrepareModels = {},
            onPrepareRecommendedPiper = {},
            onLoadPiper = {},
            onRetryUsbConnection = {},
            onFinishSetup = {},
            onOpenSettings = {},
        )
    }
}

@Preview(
    name = "会話・ダーク・大きな文字",
    showBackground = true,
    widthDp = 344,
    heightDp = 760,
    fontScale = 1.5f,
)
@Composable
private fun ConversationPreview() {
    StackChanTheme(darkTheme = true) {
        ConversationScreen(
            state = MainUiState(
                startupStatus = AppStartupStatus.READY,
                sdkStatus = SdkBootstrap.Status.Ready,
                modelsReady = true,
                piperLoaded = true,
                usbStatus = UsbConnectionStatus.READY,
                messages = listOf(
                    ChatMessage(ChatMessage.Role.USER, "今日の予定を教えて"),
                    ChatMessage(ChatMessage.Role.ASSISTANT, "今日は午後に予定があります。"),
                ),
            ),
            onOpenSettings = {},
            onAutomaticModeChanged = {},
            onStartAutomatic = {},
            onStopConversation = {},
            onStartPushToTalk = {},
            onStopPushToTalk = {},
            onRetryUsbConnection = {},
            snackbarHostState = remember { SnackbarHostState() },
        )
    }
}

private val TtsBackend.displayName: String
    get() = when (this) {
        TtsBackend.PIPER -> "標準の声"
        TtsBackend.PIPER2 -> "標準の声（新版）"
        TtsBackend.VOICEVOX -> "ずんだもん"
        else -> label
    }

@Composable
private fun TtsSelector(state: MainUiState, select: (TtsBackend) -> Unit) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    OutlinedButton(
        onClick = { choosing = true },
        modifier = Modifier.fillMaxWidth(),
        enabled = state.canStartModelMutation,
    ) {
        Text("声を選ぶ　${state.ttsBackend.displayName}")
    }
    if (choosing) {
        AlertDialog(
            onDismissRequest = { choosing = false },
            title = { Text("声を選ぶ") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                    Text("声を変えると、新しいデータが必要になることがあります。")
                    TtsBackend.entries.forEach { backend ->
                        val available = when (backend) {
                            TtsBackend.PIPER -> state.piperAarPresent
                            TtsBackend.PIPER2 -> state.piper2Available
                            TtsBackend.VOICEVOX -> state.voicevoxAvailable
                            TtsBackend.SANO -> state.sanoAvailable
                            TtsBackend.POCKET -> state.pocketAvailable
                            TtsBackend.IRODORI -> true
                            TtsBackend.IRODORI_LOCAL -> state.irodoriLocalAvailable
                        }
                        val description = when (backend) {
                            TtsBackend.PIPER -> "おすすめの声"
                            TtsBackend.PIPER2 -> "同じ声を新しい方式で再生"
                            TtsBackend.VOICEVOX -> "ずんだもん・ノーマル"
                            TtsBackend.SANO -> "小さなデータで使える日本語音声"
                            TtsBackend.POCKET -> "標準の声と自分の録音・非商用評価用"
                            TtsBackend.IRODORI -> "NucBoxに返答テキストを送って合成"
                            TtsBackend.IRODORI_LOCAL -> "通信せずスマホで合成"
                        }
                        SettingChoice(
                            title = backend.displayName,
                            subtitle = if (available) "$description（${backend.label}）" else "この端末では利用できません",
                            selected = state.ttsBackend == backend,
                            enabled = state.canStartModelMutation && available,
                        ) {
                            choosing = false
                            select(backend)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { choosing = false }) { Text("閉じる") } },
        )
    }
}

@Composable
private fun IrodoriSetup(state: MainUiState, connect: (String, String) -> Unit) {
    var url by remember(state.irodoriUrl) { mutableStateOf(state.irodoriUrl) }
    var token by remember { mutableStateOf("") }
    Text("この声を選ぶと、返答テキストを設定したサーバーに送ります。録音音声は送りません。")
    OutlinedTextField(
        value = url, onValueChange = { url = it }, singleLine = true,
        label = { Text("サーバーのHTTPS URL") }, modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = token, onValueChange = { token = it }, singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        label = { Text("アクセストークン") }, modifier = Modifier.fillMaxWidth(),
    )
    Button(
        enabled = state.canStartModelMutation && url.isNotBlank(),
        onClick = { connect(url, token); token = "" },
        modifier = Modifier.fillMaxWidth(),
    ) { Text(if (state.voicevoxBusy) "接続を確認中" else "接続を確認して保存") }
    if (state.irodoriLoaded) Text("接続済み")
}

@Composable
private fun VoicevoxSetup(state: MainUiState, prepare: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(VoicevoxAssets.CREDIT, fontWeight = FontWeight.SemiBold)
        Text("ずんだもん・ノーマル。公開時にはこのクレジットを表示してください。Android 10 以上で利用できます。")
        ModelProgressLine("VOICEVOX", state.voicevoxProgress)
        Text("初回ダウンロード: 約 81.9 MB（モデル・辞書）。試聴はスマホのスピーカーから再生します。")
        OutlinedButton(onClick = prepare, enabled = state.voicevoxAvailable && state.canStartModelMutation) {
            Text(if (state.voicevoxLoaded) "VOICEVOX を再準備" else "VOICEVOX を準備")
        }
    }
}

@Composable
private fun TtsPreviewControls(state: MainUiState, preview: () -> Unit, stop: () -> Unit) {
    if (state.ttsPreviewRunning) {
        OutlinedButton(onClick = stop, modifier = Modifier.fillMaxWidth()) {
            Text(if (state.voicevoxDiagnosticRunning) "診断を停止" else "試聴を停止")
        }
    } else {
        Button(onClick = preview, enabled = state.voiceReady && state.canStartModelMutation, modifier = Modifier.fillMaxWidth()) {
            Text("スマホで音声を試聴")
        }
    }
}

@Composable
private fun VoiceDiagnostics(state: MainUiState, diagnose: () -> Unit, stop: () -> Unit) {
    var showDiagnostics by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { showDiagnostics = !showDiagnostics }) {
        Text(if (showDiagnostics) "音声診断を閉じる" else "詳細な音声診断")
    }
    if (!showDiagnostics) return
    if (state.ttsBackend == TtsBackend.VOICEVOX) {
        if (state.voicevoxDiagnosticRunning) {
            OutlinedButton(onClick = stop) { Text("診断を停止") }
        } else {
            OutlinedButton(onClick = diagnose, enabled = state.voicevoxLoaded && state.canStartModelMutation) {
                Text("開始時間を診断（CPU 1/2/4/auto）")
            }
            Text("各設定で3回ずつ再生し、終了時にCPU4に戻します。", style = MaterialTheme.typography.bodySmall)
        }
    }
    if (state.voicevoxDiagnosticReport.isBlank()) {
        Text("声を試聴すると、ここに結果が表示されます。")
    } else {
        val context = LocalContext.current
        TextButton(onClick = {
            val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("TTS timing", state.voicevoxDiagnosticReport))
        }) { Text("診断結果をコピー") }
        androidx.compose.foundation.text.selection.SelectionContainer {
            Text(state.voicevoxDiagnosticReport.takeLast(1800), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Preview(name = "スマホ・マイク許可前", showBackground = true, widthDp = 344, heightDp = 760, fontScale = 1.5f)
@Composable
private fun PhonePermissionPreview() { PhoneModePreview(MainUiState(audioMode = ConversationAudioMode.PHONE,
    sdkStatus = SdkBootstrap.Status.Ready, modelsReady = true, pocketLoaded = true, ttsBackend = TtsBackend.POCKET)) }

@Preview(name = "スマホ・準備前", showBackground = true, widthDp = 360, heightDp = 800)
@Composable
private fun PhonePreparationPreview() { PhoneModePreview(MainUiState(audioMode = ConversationAudioMode.PHONE, sdkStatus = SdkBootstrap.Status.Ready)) }

@Composable
private fun PhoneModePreview(state: MainUiState) {
    StackChanTheme {
        ConversationScreen(state = state, onOpenSettings = {}, onAutomaticModeChanged = {}, onStartAutomatic = {},
            onStopConversation = {}, onStartPushToTalk = {}, onStopPushToTalk = {}, onRetryUsbConnection = {},
            snackbarHostState = remember { SnackbarHostState() })
    }
}
