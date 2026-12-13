package jp.stackchan.localvoicepoc.recording

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.tooling.preview.Preview
import jp.stackchan.localvoicepoc.ui.StackChanTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReferenceRecordingScreen(state:ReferenceRecordingState,microphoneGranted:Boolean,onBack:()->Unit,
    onStart:()->Unit,onStop:()->Unit,onPlay:(String?)->Unit,onStopPlayback:()->Unit,onName:(String)->Unit,onSave:()->Unit,
    microphoneDenied:Boolean=false,onOpenPermissionSettings:()->Unit={},snackbarHostState:SnackbarHostState?=null,
    voices:jp.stackchan.localvoicepoc.pocket.PocketVoiceUiState=jp.stackchan.localvoicepoc.pocket.PocketVoiceUiState(),
    canManageVoices:Boolean=false,pocketReady:Boolean=false,onImportEncoder:()->Unit={},onCreateVoice:(String)->Unit={},
    onSelectVoice:(String?)->Unit={},onCancelVoice:()->Unit={},
    onRequestDelete:(String)->Unit={},onCancelDelete:()->Unit={},onConfirmDelete:()->Unit={}) {
    var confirmExit by remember { mutableStateOf(false) }
    var confirmRetake by remember { mutableStateOf(false) }
    LaunchedEffect(state.draft, state.phase) {
        if (state.draft == null) {
            confirmRetake = false
            if (state.phase != RecordingPhase.RECORDING) confirmExit = false
        }
    }
    fun leave() {
        if (state.phase == RecordingPhase.SAVING || state.phase == RecordingPhase.STOPPING ||
            state.phase == RecordingPhase.DELETING) return
        if (state.draft != null || state.phase == RecordingPhase.RECORDING) confirmExit = true else onBack()
    }
    BackHandler { leave() }
    val idle = state.phase == RecordingPhase.IDLE && !voices.busy
    Scaffold(
        snackbarHost = { snackbarHostState?.let { SnackbarHost(it) } },
        topBar = {
            TopAppBar(
                title = { Text("自分の声を録音") },
                navigationIcon = { TextButton(onClick = { leave() }) { Text("戻る") } },
            )
        },
        bottomBar = {
            if (state.phase == RecordingPhase.RECORDING || state.phase == RecordingPhase.PLAYING) {
                RecordingTransport(state, onStop, onStopPlayback)
            }
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).imePadding(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                Text(
                    "録音はこのスマホにだけ保存します。保存した録音はこの画面で削除できます。画面を離れると未保存の録音は消えます。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            item {
                Card(
                    Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                ) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("いつもの声で読んでみましょう", style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary)
                        Text(REFERENCE_SCRIPT, style = MaterialTheme.typography.bodyLarge)
                        Text("静かな場所で、10〜20秒を目安に。最大${REFERENCE_MAX_SECONDS}秒まで録音できます。",
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!microphoneGranted && microphoneDenied) {
                        Text("マイクの使用を許可してください。許可の画面が出ない場合は端末の設定で変更できます。")
                        TextButton(onClick = onOpenPermissionSettings) { Text("端末の設定を開く") }
                    }
                    when (state.phase) {
                        RecordingPhase.RECORDING, RecordingPhase.PLAYING -> Unit
                        RecordingPhase.STOPPING -> Text("録音を停止しています")
                        RecordingPhase.SAVING -> Text("録音を保存しています")
                        RecordingPhase.DELETING -> Text("録音を削除しています")
                        RecordingPhase.IDLE -> if (state.draft == null) {
                            Button(onClick = onStart, enabled = idle, modifier = Modifier.fillMaxWidth()) {
                                Text(if (microphoneGranted) "録音を開始" else "マイクを許可")
                            }
                        } else {
                            Text("録音できました　${state.draft.durationMs / 1000}秒")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { onPlay(null) }, enabled = idle, modifier = Modifier.weight(1f)) {
                                    Text("試聴")
                                }
                                OutlinedButton(onClick = { confirmRetake = true }, enabled = idle, modifier = Modifier.weight(1f)) {
                                    Text("録り直す")
                                }
                            }
                            val length = state.name.codePointCount(0, state.name.length)
                            OutlinedTextField(
                                value = state.name,
                                onValueChange = onName,
                                label = { Text("録音の名前") },
                                singleLine = true,
                                isError = length > 40,
                                supportingText = { Text(if (length > 40) "40文字以内で入力してください" else "$length / 40文字") },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Button(
                                onClick = onSave,
                                enabled = idle && state.name.isNotBlank() && length <= 40,
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("名前を付けて保存") }
                        }
                    }
                    state.message?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                }
            }
            if (pocketReady || voices.busy) {
                item {
                    jp.stackchan.localvoicepoc.pocket.PocketVoiceChoices(
                        voices, canManageVoices, pocketReady, onImportEncoder, onSelectVoice, onCancelVoice,
                    )
                }
            } else {
                item {
                    Text("録音を読み上げに使うには、設定の「声を選ぶ」でPocket 日本語を準備してください。",
                        style = MaterialTheme.typography.bodySmall)
                }
            }
            if (state.saved.isNotEmpty()) {
                item { Text("保存した録音", style = MaterialTheme.typography.titleMedium) }
                items(state.saved, key = { it.id }) { entry ->
                    HorizontalDivider()
                    Text(entry.name, modifier = Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium)
                    Text("${entry.durationMs / 1000}秒", style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { onPlay(entry.id) }, enabled = idle) { Text("試聴") }
                        TextButton(
                            onClick = { onRequestDelete(entry.id) },
                            enabled = idle && state.deletePrompt == null,
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        ) { Text("削除") }
                    }
                    if (pocketReady) {
                        val created = voices.profiles.any { it.recordingId == entry.id }
                        OutlinedButton(
                            onClick = { onCreateVoice(entry.id) },
                            enabled = canManageVoices && voices.encoderReady && !created,
                        ) { Text(if (created) "この録音の声は作成済み" else "この録音から声を作る") }
                    }
                }
            }
        }
    }
    if (confirmRetake) {
        AlertDialog(
            onDismissRequest = { confirmRetake = false },
            title = { Text("録り直しますか？") },
            text = { Text("今の未保存の録音は消えます。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmRetake = false
                    onStart()
                }) { Text("録り直す") }
            },
            dismissButton = { TextButton(onClick = { confirmRetake = false }) { Text("キャンセル") } },
        )
    }
    state.deletePrompt?.let { entry ->
        AlertDialog(onDismissRequest=onCancelDelete,title={Text("録音を削除しますか？")},
            text={Text("「${entry.name}」の録音を削除します。作成済みの声と現在の選択は残ります。録音は元に戻せません。")},
            confirmButton={TextButton(onClick=onConfirmDelete,enabled=!voices.busy,colors=ButtonDefaults.textButtonColors(contentColor=MaterialTheme.colorScheme.error)){Text("削除")}},
            dismissButton={TextButton(onClick=onCancelDelete){Text("キャンセル")}})
    }
    if(confirmExit)AlertDialog(onDismissRequest={confirmExit=false},title={Text("録音画面を閉じますか？")},
        text={Text("未保存の録音は破棄されます。保存した録音は残ります。")},
        confirmButton={TextButton(onClick={confirmExit=false;onBack()}){Text("破棄して閉じる")}},
        dismissButton={TextButton(onClick={confirmExit=false}){Text("続ける")}})
}

@Composable
private fun RecordingTransport(state: ReferenceRecordingState, onStop: () -> Unit, onStopPlayback: () -> Unit) {
    Surface(tonalElevation = 3.dp) {
        Column(
            Modifier.navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (state.phase == RecordingPhase.RECORDING) {
                Text("録音中　${state.durationMs / 1000}秒", style = MaterialTheme.typography.titleMedium)
                LinearProgressIndicator(progress = { state.level }, modifier = Modifier.fillMaxWidth())
                Button(onClick = onStop, modifier = Modifier.fillMaxWidth()) { Text("録音を停止") }
            } else {
                OutlinedButton(onClick = onStopPlayback, modifier = Modifier.fillMaxWidth()) { Text("再生を停止") }
            }
        }
    }
}

@Preview(name="声の録音・台本",showBackground=true,widthDp=344,heightDp=760,fontScale=1.5f)
@Composable
private fun RecordingScriptPreview(){StackChanTheme{ReferenceRecordingScreen(ReferenceRecordingState(open=true),true,{},{},{},{},{},{},{})}}

@Preview(name="声の録音・保存前",showBackground=true,widthDp=360,heightDp=800)
@Composable
private fun RecordingSavePreview(){StackChanTheme{ReferenceRecordingScreen(ReferenceRecordingState(open=true,draft=RecordingDraft(ByteArray(48000),24000),name="いつもの声"),true,{},{},{},{},{},{},{})}}
