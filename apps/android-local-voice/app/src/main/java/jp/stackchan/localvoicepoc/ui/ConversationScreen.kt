package jp.stackchan.localvoicepoc.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.composables.icons.lucide.R as LucideR
import jp.stackchan.localvoicepoc.audio.ConversationAudioMode
import jp.stackchan.localvoicepoc.conversation.ConversationPhase
import jp.stackchan.localvoicepoc.voicevox.TtsBackend
import jp.stackchan.localvoicepoc.voicevox.VoicevoxAssets

private enum class ConversationActionKind { START_AUTOMATIC, START_RECORDING, FINISH_RECORDING, STOP }

private data class ConversationAction(
    val kind: ConversationActionKind,
    val label: String,
    val icon: Int,
    val enabled: Boolean,
)

private fun conversationAction(state: MainUiState): ConversationAction = when {
    state.automaticMode && state.phase == ConversationPhase.IDLE -> ConversationAction(
        ConversationActionKind.START_AUTOMATIC,
        if (state.canRequestMicrophone) "マイクを許可" else "自動会話をはじめる",
        LucideR.drawable.lucide_ic_radio,
        state.pipelineReady || state.canRequestMicrophone,
    )
    state.automaticMode -> ConversationAction(
        ConversationActionKind.STOP,
        "自動会話を停止",
        LucideR.drawable.lucide_ic_square_stop,
        true,
    )
    state.phase == ConversationPhase.IDLE -> ConversationAction(
        ConversationActionKind.START_RECORDING,
        if (state.canRequestMicrophone) "マイクを許可" else "話しかける",
        LucideR.drawable.lucide_ic_mic,
        state.pipelineReady || state.canRequestMicrophone,
    )
    state.phase == ConversationPhase.RECORDING && !state.physicalPtt -> ConversationAction(
        ConversationActionKind.FINISH_RECORDING,
        "話し終わった",
        LucideR.drawable.lucide_ic_message_circle,
        true,
    )
    else -> ConversationAction(
        ConversationActionKind.STOP,
        if (state.physicalPtt && state.phase == ConversationPhase.RECORDING) "録音を取り消す" else "応答を止める",
        LucideR.drawable.lucide_ic_square_stop,
        true,
    )
}

private fun phaseLabel(phase: ConversationPhase): String = when (phase) {
    ConversationPhase.IDLE -> "何を話そうか？"
    ConversationPhase.CONNECTING -> "マイクを準備しています"
    ConversationPhase.LISTENING -> "どうぞ、話しかけてね"
    ConversationPhase.RECORDING -> "聞いています"
    ConversationPhase.TRANSCRIBING -> "声を聞き取っています"
    ConversationPhase.THINKING -> "考えています"
    ConversationPhase.SPEAKING -> "話しています"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ConversationScreen(
    state: MainUiState,
    onAudioModeSelected: (ConversationAudioMode) -> Unit = {},
    onOpenSettings: () -> Unit,
    onAutomaticModeChanged: (Boolean) -> Unit,
    onStartAutomatic: () -> Unit,
    onStopConversation: () -> Unit,
    onStartPushToTalk: () -> Unit,
    onStopPushToTalk: () -> Unit,
    onRetryUsbConnection: () -> Unit,
    snackbarHostState: SnackbarHostState,
) {
    val history = rememberLazyListState()
    var followConversation by remember { mutableStateOf(true) }
    LaunchedEffect(history) {
        snapshotFlow { history.isScrollInProgress }.collect { scrolling ->
            if (!scrolling) followConversation = !history.canScrollForward
        }
    }
    val hasDraft = state.assistantDraft.isNotBlank()
    val count = state.messages.size + if (hasDraft) 1 else 0
    val dock = state.audioMode == ConversationAudioMode.DOCK
    val needsUsb = dock && state.usbStatus != UsbConnectionStatus.READY
    val needsPermission = !dock && !state.microphoneGranted
    val preparing = state.modelSetupRunning || state.piperBusy || state.voicevoxBusy || state.pocketBusy || state.sanoBusy
    val status = when {
        preparing -> "会話の準備をしています"
        state.audioTransition -> "切り替えています"
        !state.assetsReady -> "会話の準備が必要です"
        needsUsb -> when (state.usbStatus) {
            UsbConnectionStatus.CONNECTING -> "接続しています"
            UsbConnectionStatus.PERMISSION_PENDING -> "USBの許可を待っています"
            UsbConnectionStatus.ERROR -> "接続が途切れました"
            else -> "USBでつないでね"
        }
        needsPermission -> "マイクを使ってもいい？"
        else -> phaseLabel(state.phase)
    }
    val ready = state.pipelineReady && state.phase == ConversationPhase.IDLE
    Scaffold(
        topBar = {
            Row(
                Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("ｽﾀｯｸﾁｬﾝ", style = MaterialTheme.typography.titleLarge)
                    if (state.ttsBackend == TtsBackend.VOICEVOX) {
                        Text(VoicevoxAssets.CREDIT, style = MaterialTheme.typography.labelSmall)
                    }
                }
                DeviceMenu(state, onAudioModeSelected)
                IconButton(onClick = onOpenSettings, enabled = state.phase == ConversationPhase.IDLE) {
                    LucideIcon(LucideR.drawable.lucide_ic_settings, "設定")
                }
            }
        },
        bottomBar = {
            ConversationControlBar(state, onAutomaticModeChanged, onStartAutomatic, onStopConversation,
                onStartPushToTalk, onStopPushToTalk)
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            val compact = maxHeight < 390.dp
            val hasHistory = count > 0
            val showRecovery = !state.audioTransition && (!state.assetsReady || needsUsb || needsPermission)
            Column(Modifier.widthIn(max = 620.dp).fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                if (hasHistory && !showRecovery) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StackChanFace(54.dp, state.phase, state.audioLevel)
                        Spacer(Modifier.width(10.dp))
                        StatusText(if (ready) "話しかけられます" else status, true)
                    }
                }
                LazyColumn(
                    state = history,
                    modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = if (!hasHistory) Arrangement.Center else Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(vertical = 12.dp),
                ) {
                    if (hasHistory) {
                        itemsIndexed(state.messages) { _, message -> MessageBubble(message) }
                        if (hasDraft) item { MessageBubble(ChatMessage(ChatMessage.Role.ASSISTANT, state.assistantDraft)) }
                    }
                    if (!hasHistory || showRecovery) item {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (!hasHistory) StackChanFace(if (compact) 112.dp else 208.dp, state.phase, state.audioLevel)
                            StatusText(status, hasHistory)
                            when {
                                state.audioTransition -> LinearProgressIndicator()
                                preparing -> LinearProgressIndicator()
                                !state.assetsReady -> TextButton(onClick = onOpenSettings) { Text("設定で準備") }
                                needsUsb -> {
                                    if (state.usbStatus == UsbConnectionStatus.ERROR || state.usbStatus == UsbConnectionStatus.DISCONNECTED) {
                                        OutlinedButton(onClick = onRetryUsbConnection) { Text("再接続") }
                                    } else LinearProgressIndicator()
                                    TextButton(
                                        onClick = { onAudioModeSelected(ConversationAudioMode.PHONE) },
                                        enabled = state.canChangeAudioMode,
                                    ) { Text("スマホで話す") }
                                }
                                needsPermission -> {
                                    Hint("話しかけた声をこのスマホで聞き取ります。許可した後も、会話を始めるまでマイクはオフです。")
                                    if (state.microphoneDenied) {
                                        val context = LocalContext.current
                                        TextButton(onClick = {
                                            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                "package:${context.packageName}".toUri()))
                                        }) { Text("権限の設定を開く") }
                                    }
                                }
                                ready -> Hint(if (state.automaticMode) "会話を始めると、声に合わせて返事をします" else "「話しかける」を押して、ひとことどうぞ")
                                state.phase == ConversationPhase.RECORDING && !state.automaticMode ->
                                    Hint(if (state.physicalPtt) "話し終わったら、頭から手を離してね" else "話し終わったら、下のボタンを押してね")
                                state.phase == ConversationPhase.LISTENING -> Hint("話し終わると、自動で返事をします")
                            }
                        }
                    }
                }
            }
            LaunchedEffect(showRecovery, count, state.assistantDraft) {
                if (!hasHistory) return@LaunchedEffect
                if (showRecovery) {
                    history.scrollToItem(count)
                } else if (followConversation && !history.isScrollInProgress) {
                    // Follow streamed replies, including messages taller than the viewport.
                    if (history.layoutInfo.visibleItemsInfo.lastOrNull()?.index != count - 1) history.scrollToItem(count - 1)
                    val last = history.layoutInfo.visibleItemsInfo.lastOrNull() ?: return@LaunchedEffect
                    val overflow = last.offset + last.size - history.layoutInfo.viewportEndOffset
                    if (overflow > 0) history.scrollBy(overflow.toFloat())
                }
            }
        }
    }
}

@Composable
private fun ConversationControlBar(
    state: MainUiState,
    onAutomaticModeChanged: (Boolean) -> Unit,
    onStartAutomatic: () -> Unit,
    onStopConversation: () -> Unit,
    onStartPushToTalk: () -> Unit,
    onStopPushToTalk: () -> Unit,
) {
    val action = conversationAction(state)
    val active = state.phase != ConversationPhase.IDLE
    Surface(shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), shadowElevation = 3.dp) {
        Box(Modifier.fillMaxWidth().navigationBarsPadding().imePadding(), contentAlignment = Alignment.Center) {
            Column(
                Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (!active) {
                    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large)
                        .background(MaterialTheme.colorScheme.surfaceContainer).padding(4.dp).selectableGroup()) {
                        for (automatic in listOf(false, true)) {
                            val selected = automatic == state.automaticMode
                            Box(
                                Modifier.weight(1f).clip(MaterialTheme.shapes.large)
                                    .then(if (selected) Modifier.background(MaterialTheme.colorScheme.primaryContainer) else Modifier)
                                    .selectable(selected, enabled = !state.audioTransition, role = Role.Tab,
                                        onClick = { onAutomaticModeChanged(automatic) })
                                    .heightIn(min = 48.dp).padding(6.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(if (automatic) "自動会話" else "押して話す",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                } else if (state.phase == ConversationPhase.RECORDING || state.phase == ConversationPhase.LISTENING) {
                    Text(if (state.audioMode == ConversationAudioMode.DOCK) "本体のマイク使用中" else "スマホのマイク使用中",
                        style = MaterialTheme.typography.labelMedium)
                    LinearProgressIndicator(progress = { state.audioLevel.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().clearAndSetSemantics {})
                }
                Button(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp),
                    colors = if (active) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary)
                        else ButtonDefaults.buttonColors(),
                    enabled = action.enabled && !state.audioTransition,
                    onClick = when (action.kind) {
                        ConversationActionKind.START_AUTOMATIC -> onStartAutomatic
                        ConversationActionKind.START_RECORDING -> onStartPushToTalk
                        ConversationActionKind.FINISH_RECORDING -> onStopPushToTalk
                        ConversationActionKind.STOP -> onStopConversation
                    },
                ) {
                    LucideIcon(action.icon, null)
                    Spacer(Modifier.width(10.dp))
                    Text(action.label, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

@Composable
private fun StatusText(label: String, compact: Boolean) {
    Text(label, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineSmall,
        textAlign = TextAlign.Center)
}

@Composable
private fun Hint(label: String) {
    Text(label, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun DeviceMenu(state: MainUiState, select: (ConversationAudioMode) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val dock = state.audioMode == ConversationAudioMode.DOCK
    Box {
        TextButton(onClick = { expanded = true }, enabled = state.canChangeAudioMode) {
            LucideIcon(if (dock) LucideR.drawable.lucide_ic_usb else LucideR.drawable.lucide_ic_smartphone, null)
            Spacer(Modifier.width(6.dp))
            Text(if (dock) "本体" else "スマホ")
            LucideIcon(LucideR.drawable.lucide_ic_chevron_down, "会話に使う機器")
        }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            ConversationAudioMode.entries.forEach { mode ->
                DropdownMenuItem(
                    text = { Text(if (mode == ConversationAudioMode.DOCK) "ｽﾀｯｸﾁｬﾝ本体" else "スマホ") },
                    leadingIcon = { RadioButton(selected = mode == state.audioMode, onClick = null) },
                    enabled = state.canChangeAudioMode,
                    onClick = {
                        expanded = false
                        if (mode != state.audioMode) select(mode)
                    },
                )
            }
        }
    }
}

@Composable
private fun MessageBubble(message: ChatMessage) {
    val user = message.role == ChatMessage.Role.USER
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = if (user) Alignment.CenterEnd else Alignment.CenterStart) {
        Surface(
            modifier = Modifier.widthIn(max = maxWidth * .88f),
            shape = RoundedCornerShape(20.dp, 20.dp, if (user) 4.dp else 20.dp, if (user) 20.dp else 4.dp),
            color = if (user) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
        ) {
            val speaker = if (user) "あなた" else "ｽﾀｯｸﾁｬﾝ"
            Text(message.text, style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                    .clearAndSetSemantics { contentDescription = "$speaker、${message.text}" })
        }
    }
}
