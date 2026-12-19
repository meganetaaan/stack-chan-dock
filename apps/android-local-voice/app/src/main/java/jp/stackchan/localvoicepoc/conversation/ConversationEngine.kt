package jp.stackchan.localvoicepoc.conversation

import android.util.Log
import jp.stackchan.localvoicepoc.audio.PcmAudioSink
import jp.stackchan.localvoicepoc.audio.PcmAudioSource
import jp.stackchan.localvoicepoc.audio.PcmWav
import jp.stackchan.localvoicepoc.diagnostics.RecognitionCapture
import jp.stackchan.localvoicepoc.diagnostics.RecognitionCaptureStore
import jp.stackchan.localvoicepoc.diagnostics.RecognitionCaptureTrigger
import jp.stackchan.localvoicepoc.diagnostics.PttTrace
import jp.stackchan.localvoicepoc.model.DialogueMessage
import jp.stackchan.localvoicepoc.model.GenerationRequest
import jp.stackchan.localvoicepoc.model.LocalLanguageModel
import jp.stackchan.localvoicepoc.piper.SpeechSynthesizer
import jp.stackchan.localvoicepoc.speech.LocalSpeechRecognizer
import jp.stackchan.localvoicepoc.speech.PttRecognizer
import jp.stackchan.localvoicepoc.util.Pcm
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicBoolean

class ConversationEngine(
    @Volatile private var audioSource: PcmAudioSource,
    @Volatile private var audioSink: PcmAudioSink,
    private val synthesizer: SpeechSynthesizer,
    private val speechRecognizer: LocalSpeechRecognizer,
    private val languageModel: LocalLanguageModel,
    private val recognitionCaptureStore: RecognitionCaptureStore? = null,
    private val endpointDetectorFactory: () -> SpeechEndpointDetector = { EndpointDetector() },
    private val pttRecognizer: PttRecognizer? = null,
    private val batchPtt: () -> Boolean = { false },
    private val reportPtt: (String) -> Unit = {},
    private val directAudioPtt: () -> Boolean = { false },
    private val evaluatePtt: Boolean = false,
    private val causalAudioPtt: () -> CausalAudioPtt? = { null },
) : AutoCloseable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val closeRequested = AtomicBoolean(false)
    private val closeCompleted = CompletableDeferred<Unit>()
    private val detector = lazy(endpointDetectorFactory)
    private val mutableEvents = MutableSharedFlow<ConversationEvent>(extraBufferCapacity = 64)
    private val history = ArrayDeque<Pair<String, String>>()

    val events: SharedFlow<ConversationEvent> = mutableEvents.asSharedFlow()

    @Volatile private var sessionJob: Job? = null
    @Volatile private var ptt: PttTrace? = null
    val hasSession get() = sessionJob != null

    suspend fun switchAudio(source: PcmAudioSource, sink: PcmAudioSink) {
        stop()
        check(!closeRequested.get())
        audioSource = source
        audioSink = sink
    }

    @Synchronized
    fun startAutomatic() {
        check(!closeRequested.get()) { "ConversationEngineは終了済みです" }
        check(ptt == null) { "Push-to-talk recording is already running" }
        check(sessionJob == null) { "A conversation session is already running" }
        check(synthesizer.isLoaded) { "音声の準備ができていません" }
        check(languageModel.isLoaded) { "会話モデルの準備ができていません" }

        sessionJob = scope.launch {
            try {
                while (isActive) {
                    emitPhase(ConversationPhase.CONNECTING)
                    val audio = captureAutomaticUtterance()
                    processUtterance(audio, RecognitionCaptureTrigger.AUTOMATIC)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                mutableEvents.emit(
                    ConversationEvent.Failure(error.message ?: error::class.java.simpleName, error),
                )
            } finally {
                audioSource.stop()
                withContext(NonCancellable) {
                    audioSink.abort()
                    sessionJob = null
                    emitPhase(ConversationPhase.IDLE)
                }
            }
        }
    }

    @Synchronized
    fun startPushToTalk(remoteStartNs: Long? = null) {
        check(!closeRequested.get()) { "ConversationEngineは終了済みです" }
        check(sessionJob == null) { "A conversation session is already running" }
        check(synthesizer.isLoaded) { "音声の準備ができていません" }
        val causal = causalAudioPtt()
        if (causal == null) check(languageModel.isLoaded) { "会話モデルの準備ができていません" }

        val trace = PttTrace(remoteStartNs)
        ptt = trace
        val job = scope.launch(trace, start = CoroutineStart.LAZY) {
            try {
                if (causal == null) recordPushToTalk(trace) else recordCausalPushToTalk(trace, causal)
            } catch (cancelled: CancellationException) {
                trace.outcome = "cancelled"
                throw cancelled
            } catch (error: Throwable) {
                trace.outcome = "error"
                mutableEvents.emit(ConversationEvent.Failure(error.message ?: error::class.java.simpleName, error))
            } finally {
                audioSource.stop()
                withContext(NonCancellable) {
                    reportPtt(trace.json(audioSink.usbOutput))
                    synchronized(this@ConversationEngine) {
                        ptt = null
                        sessionJob = null
                    }
                    emitPhase(ConversationPhase.IDLE)
                }
            }
        }
        sessionJob = job
        job.start()
    }

    private suspend fun recordPushToTalk(trace: PttTrace) = coroutineScope {
        emitPhase(ConversationPhase.CONNECTING)
        val directAudio = directAudioPtt()
        check(!directAudio || languageModel.supportsDirectAudio) { "Direct audio requires a prepared Gemma 4 model" }
        if (directAudio) trace.mode = "gemma-audio-whole-turn"
        val input = PttAudio(this, audioSource.sampleRate, trace, if (directAudio) null else pttRecognizer, batchPtt())
        try {
            audioSource.pttChunks { trace.releaseNs != null }.collect { chunk ->
                val first = trace.lastPcmNs == null
                input.accept(chunk)
                if (first && trace.releaseNs == null) emitPhase(ConversationPhase.RECORDING)
                mutableEvents.tryEmit(ConversationEvent.AudioLevel(Pcm.rms16Le(chunk)))
            }
            if (trace.releaseNs == null) return@coroutineScope
            if (input.tooShort) {
                trace.outcome = "short"
                mutableEvents.emit(ConversationEvent.Failure("録音が短すぎます。"))
                return@coroutineScope
            }
            if (!directAudio) emitPhase(ConversationPhase.TRANSCRIBING)
            val (audio, text) = input.finish()
            currentCoroutineContext().ensureActive()
            if (directAudio) {
                emitPhase(ConversationPhase.THINKING)
                val response = generateAndSpeak(DIRECT_AUDIO_PROMPT, PcmWav.encode(audio, audioSource.sampleRate))
                check(response.isNotBlank()) { "LLM returned an empty response" }
                mutableEvents.emit(ConversationEvent.AssistantText(response))
                trace.outcome = if (trace.queuedNs != null) "ok" else "no_audio"
            } else {
                processUtterance(audio, RecognitionCaptureTrigger.PUSH_TO_TALK, text)
            }
        } finally {
            input.cancel()
        }
    }

    private suspend fun recordCausalPushToTalk(trace: PttTrace, causal: CausalAudioPtt) = coroutineScope {
        val source = audioSource
        check(source.sampleRate == 16_000 && source.channelCount == 1 && source.bytesPerSample == 2) {
            "Gemmaには16 kHzのモノラル音声が必要です。"
        }
        trace.mode = "gemma-audio-incremental"
        val frames = Channel<ByteArray>(capacity = 150)
        var bytes = 0
        val reply = async {
            generateAndSpeak(
                DIRECT_AUDIO_PROMPT,
                generated = causal.reply(frames.receiveAsFlow(), SYSTEM_PROMPT) { count ->
                    val now = System.nanoTime()
                    if (trace.firstAcceptNs == null) trace.firstAcceptNs = now
                    if (trace.releaseNs == null) trace.pcmBytesBeforeRelease += count
                },
            )
        }
        try {
            source.pttChunks { trace.releaseNs != null }.collect { chunk ->
                if (chunk.isEmpty()) return@collect
                check(chunk.size % 2 == 0 && bytes + chunk.size <= 960_000) {
                    "録音は30秒以内にしてください。"
                }
                val first = bytes == 0
                bytes += chunk.size
                trace.lastPcmNs = System.nanoTime()
                check(frames.trySend(chunk.copyOf()).isSuccess) {
                    "Gemmaが録音の速度に追いつけませんでした。"
                }
                if (first && trace.releaseNs == null) emitPhase(ConversationPhase.RECORDING)
                mutableEvents.tryEmit(ConversationEvent.AudioLevel(Pcm.rms16Le(chunk)))
            }
            if (trace.releaseNs == null) return@coroutineScope
            if (bytes < 8_000) {
                trace.outcome = "short"
                mutableEvents.emit(ConversationEvent.Failure("録音が短すぎます。"))
                return@coroutineScope
            }
            emitPhase(ConversationPhase.THINKING)
            frames.close()
            val response = reply.await()
            check(response.isNotBlank()) { "Gemmaの返答が空でした。" }
            mutableEvents.emit(ConversationEvent.AssistantText(response))
            trace.outcome = if (trace.queuedNs != null) "ok" else "no_audio"
        } finally {
            reply.cancel()
            frames.cancel()
        }
    }

    @Synchronized
    fun stopPushToTalkAndProcess(releasedNs: Long = System.nanoTime()) {
        check(!closeRequested.get()) { "ConversationEngineは終了済みです" }
        val trace = ptt ?: return
        if (trace.releaseNs != null) return
        trace.releaseNs = releasedNs
        audioSource.finishInput()
    }

    suspend fun stop() {
        val activeSession = sessionJob
        activeSession?.cancel()
        audioSource.stop()
        synthesizer.cancel()
        languageModel.cancel()
        audioSink.abort()
        activeSession?.join()
        synchronized(this) {
            if (sessionJob === activeSession) {
                ptt = null
                sessionJob = null
            }
        }
        emitPhase(ConversationPhase.IDLE)
    }

    private suspend fun captureAutomaticUtterance(): ByteArray {
        detector.value.reset()
        val accumulator = UtteranceAccumulator()
        var started = false
        return audioSource.chunks()
            .mapNotNull { chunk ->
                if (!started) {
                    started = true
                    emitPhase(ConversationPhase.LISTENING)
                }
                mutableEvents.tryEmit(ConversationEvent.AudioLevel(Pcm.rms16Le(chunk)))
                val speech = detector.value.isSpeech(chunk)
                val wasCapturing = accumulator.isCapturing
                val result = accumulator.accept(chunk, speech, chunkDurationMilliseconds(chunk))
                when {
                    !wasCapturing && accumulator.isCapturing -> emitPhase(ConversationPhase.RECORDING)
                    wasCapturing && !accumulator.isCapturing && result == null -> {
                        emitPhase(ConversationPhase.LISTENING)
                    }
                }
                result
            }
            .first()
            .also { audioSource.stop() }
    }

    private suspend fun processUtterance(
        audio: ByteArray,
        trigger: RecognitionCaptureTrigger,
        decoded: String? = null,
    ) = coroutineScope {
        val trace = currentCoroutineContext()[PttTrace]
        if (trace == null) emitPhase(ConversationPhase.TRANSCRIBING)
        val capture = if (recognitionCaptureStore == null) null
        else async(Dispatchers.IO) { saveRecognitionCapture(audio, trigger) }
        var rawTranscription: String? = null
        val transcription = try {
            rawTranscription = decoded ?: speechRecognizer.transcribe(audio, audioSource.sampleRate).also {
                trace?.finalNs = System.nanoTime()
            }
            currentCoroutineContext().ensureActive()
            TranscriptionSanitizer.sanitize(rawTranscription).also { sanitized ->
                if (capture != null) launch { recordRecognitionResult(capture.await(), rawTranscription, sanitized) }
            }
        } catch (error: Throwable) {
            if (capture != null) recordRecognitionResult(capture.await(), rawTranscription, null, error)
            throw error
        } ?: run {
            trace?.outcome = "empty"
            return@coroutineScope
        }
        mutableEvents.emit(ConversationEvent.UserText(transcription))

        emitPhase(ConversationPhase.THINKING)
        val response = generateAndSpeak(transcription).trim()
        if (response.isEmpty()) error("LLM returned an empty response")

        if (!(evaluatePtt && trace != null)) {
            history.addLast(transcription to response)
            while (history.size > MAX_HISTORY_TURNS) history.removeFirst()
        }
        mutableEvents.emit(ConversationEvent.AssistantText(response))
        trace?.outcome = if (trace.queuedNs != null) "ok" else "no_audio"
    }

    internal suspend fun generateAndSpeak(
        userText: String,
        audioWav: ByteArray? = null,
        generated: Flow<String>? = null,
    ): String = coroutineScope {
        val trace = currentCoroutineContext()[PttTrace]
        val freshConversation = audioWav != null || (evaluatePtt && trace != null)
        val sentenceChannel = Channel<String>(capacity = 2)
        suspend fun speak(sentence: String) {
            if (trace?.sentenceNs == null) trace?.sentenceNs = System.nanoTime()
            sentenceChannel.send(sentence)
        }
        val chunker = SentenceChunker(tokenCount = synthesizer.tokenCount)
        var audioBegun = false

        val speaker = launch(Dispatchers.IO) {
            var synthesisCompleted = false
            try {
                for (sentence in sentenceChannel) {
                    var captionSent = false
                    synthesizer.synthesize(sentence).collect { chunk ->
                        if (chunk.samples.isEmpty()) return@collect
                        if (!audioBegun) {
                            trace?.ttsNs = System.nanoTime()
                            audioSink.begin(chunk.sampleRate)
                            audioBegun = true
                            emitPhase(ConversationPhase.SPEAKING)
                        }
                        if (!captionSent) {
                            audioSink.setCaption(sentence)
                            captionSent = true
                        }
                        audioSink.write(chunk.samples)
                    }
                }
                synthesisCompleted = true
            } finally {
                if (audioBegun) {
                    withContext(NonCancellable) {
                        if (synthesisCompleted) {
                            audioSink.finish()
                        } else {
                            audioSink.abort()
                        }
                    }
                }
            }
        }

        val response = StringBuilder()
        try {
            val tokens = generated ?: languageModel.generate(
                GenerationRequest(
                    systemInstruction = SYSTEM_PROMPT,
                    history = if (freshConversation) emptyList() else history.flatMap { (user, assistant) ->
                        listOf(
                            DialogueMessage(DialogueMessage.Role.USER, user),
                            DialogueMessage(DialogueMessage.Role.ASSISTANT, assistant),
                        )
                    },
                    userText = userText,
                    audioWav = audioWav,
                    freshConversation = freshConversation,
                ),
            )
            tokens.collect { chunk ->
                val delta = chunk.replace("\u0000", "")
                if (delta.isNotEmpty()) {
                    if (trace?.textNs == null && delta.isNotBlank()) trace?.textNs = System.nanoTime()
                    response.append(delta)
                    mutableEvents.emit(ConversationEvent.AssistantDraft(response.toString().trimStart()))
                    chunker.push(delta).forEach { speak(it) }
                }
            }
            chunker.flush()?.let { speak(it) }
        } catch (error: Throwable) {
            sentenceChannel.close(error)
            throw error
        } finally {
            sentenceChannel.close()
        }

        listOf(speaker).joinAll()
        response.toString().trim()
    }

    private suspend fun emitPhase(phase: ConversationPhase) {
        mutableEvents.emit(ConversationEvent.PhaseChanged(phase))
    }

    private fun chunkDurationMilliseconds(chunk: ByteArray): Int {
        val bytesPerSecond = audioSource.sampleRate * audioSource.channelCount * audioSource.bytesPerSample
        return (chunk.size.toLong() * 1_000L / bytesPerSecond).toInt().coerceAtLeast(1)
    }

    private suspend fun saveRecognitionCapture(
        audio: ByteArray,
        trigger: RecognitionCaptureTrigger,
    ): RecognitionCapture? {
        val store = recognitionCaptureStore ?: return null
        return try {
            store.save(audio, audioSource.sampleRate, trigger)
        } catch (error: Throwable) {
            Log.w(TAG, "Could not save recognition capture", error)
            null
        }
    }

    private suspend fun recordRecognitionResult(
        capture: RecognitionCapture?,
        rawTranscription: String?,
        sanitizedTranscription: String?,
        error: Throwable? = null,
    ) {
        if (capture == null) return
        try {
            recognitionCaptureStore?.recordRecognitionResult(
                capture,
                rawTranscription,
                sanitizedTranscription,
                error,
            )
        } catch (storageError: Throwable) {
            Log.w(TAG, "Could not update recognition capture metadata", storageError)
        }
    }

    override fun close() {
        if (!closeRequested.compareAndSet(false, true)) return
        cleanupScope.launch {
            try {
                try {
                    stop()
                } catch (error: Throwable) {
                    Log.w(TAG, "ConversationEngine stop failed during close", error)
                }
                if (detector.isInitialized()) {
                    runCatching { detector.value.close() }
                        .onFailure { Log.w(TAG, "Endpoint detector close failed", it) }
                }
                runCatching { pttRecognizer?.close() }
                    .onFailure { Log.w(TAG, "PTT recognizer close failed", it) }
                runCatching { speechRecognizer.close() }
                    .onFailure { Log.w(TAG, "Speech recognizer close failed", it) }
                runCatching { languageModel.close() }
                    .onFailure { Log.w(TAG, "Language model close failed", it) }
                runCatching { synthesizer.close() }
                    .onFailure { Log.w(TAG, "Speech synthesizer close failed", it) }
                runCatching { audioSink.stop() }
                    .onFailure { Log.w(TAG, "Audio sink close failed", it) }
            } finally {
                scope.cancel()
                closeCompleted.complete(Unit)
                cleanupScope.cancel()
            }
        }
    }

    internal suspend fun awaitClosed() = closeCompleted.await()

    private companion object {
        const val TAG = "ConversationEngine"
        const val MAX_HISTORY_TURNS = 4
        const val SYSTEM_PROMPT =
            "あなたは手のひらサイズのロボット『ｽﾀｯｸﾁｬﾝ』です。" +
                "自然な日本語で、親しみはあるが簡潔に答えてください。" +
                "返答は原則1〜3文、読み上げやすい文章にし、Markdownや箇条書きは使わないでください。" +
                "内部推論や思考過程は出力しないでください。"
    }
}

private const val DIRECT_AUDIO_PROMPT =
    "\u97f3\u58f0\u306e\u767a\u8a00\u3092\u805e\u3044\u3066\u3001\u65e5\u672c\u8a9e\u3067\u77ed\u304f\u7b54\u3048\u3066\u304f\u3060\u3055\u3044\u3002\u6587\u5b57\u8d77\u3053\u3057\u3084\u524d\u7f6e\u304d\u306f\u4e0d\u8981\u3067\u3059\u3002"
