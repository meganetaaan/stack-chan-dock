package jp.stackchan.localvoicepoc.irodori

import android.content.Context
import android.net.Uri
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import jp.stackchan.localvoicepoc.piper.SpeechSynthesizer

internal const val LOCAL_MODEL_SIZE = 1759669920L
internal const val LOCAL_MODEL_HASH = "de80a83609274d9808ea59ddcafdf5ec6208b5e7c73aa273493a7b4250f59976"

internal suspend fun awaitWorkerReady(
    executor: Executor, stop: () -> Unit, read: () -> String,
): String = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { stop() }
    executor.execute {
        if (continuation.isActive) continuation.resumeWith(runCatching(read))
    }
}

internal class IrodoriLocalAssets(private val context: Context) {
    private val directory = File(context.filesDir, "irodori-pdd2")
    val model = File(directory, "model.gguf")

    suspend fun import(uri: Uri) = withContext(Dispatchers.IO) {
        check(directory.isDirectory || directory.mkdirs())
        check(directory.usableSpace > LOCAL_MODEL_SIZE + 64L * 1024 * 1024) { "モデルの取り込みには約1.9 GBの空きが必要です" }
        val temporary = File.createTempFile("irodori-model-", ".partial", directory)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var size = 0L
            checkNotNull(context.contentResolver.openInputStream(uri)).use { input ->
                temporary.outputStream().use { output ->
                    val buffer = ByteArray(256 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        size += count
                        check(size <= LOCAL_MODEL_SIZE) { "DeNA 2ステップのQ8モデルを選んでください" }
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                    }
                }
            }
            check(size == LOCAL_MODEL_SIZE && digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) } == LOCAL_MODEL_HASH) {
                "DeNA 2ステップのQ8モデルを選んでください"
            }
            currentCoroutineContext().ensureActive()
            android.system.Os.rename(temporary.path, model.path)
        } finally {
            temporary.delete()
        }
    }

    fun voice(): File {
        val voice = File(directory, "dock.voice.gguf")
        if (!voice.isFile) {
            check(directory.isDirectory || directory.mkdirs())
            val temp = File.createTempFile("irodori-voice-", ".partial", directory)
            try {
                context.assets.open("irodori/dock.voice.gguf").use { input ->
                    temp.outputStream().use { input.copyTo(it) }
                }
                android.system.Os.rename(temp.path, voice.path)
            } finally { temp.delete() }
        }
        return voice
    }
}

internal class LocalIrodoriSynthesizer(private val context: Context) : SpeechSynthesizer {
    private companion object {
        val timeouts = Executors.newSingleThreadScheduledExecutor { task ->
            Thread(task, "Irodori pipe timeout").apply { isDaemon = true }
        }
        val handshakes = Executors.newSingleThreadExecutor { task ->
            Thread(task, "Irodori worker readiness").apply { isDaemon = true }
        }
    }

    private data class Command(val binary: File, val model: File, val voice: File)
    private data class Worker(val process: Process, val reader: BufferedReader, val writer: BufferedWriter) {
        fun readLine(seconds: Long): String {
            val deadline = timeouts.schedule({ stop() }, seconds, TimeUnit.SECONDS)
            return try { checkNotNull(reader.readLine()) { "端末内Irodoriの処理が停止しました" } }
            finally { deadline.cancel(false) }
        }
        fun stop() { process.destroyForcibly() }
    }

    private val gate = Mutex()
    private val resident = AtomicReference<Worker?>()
    private val active = AtomicReference<Worker?>()
    private val executable get() = File(context.applicationInfo.nativeLibraryDir, "libirodori_worker.so")
    val available get() = executable.canExecute()
    @Volatile private var installation: Command? = null
    override val isLoaded get() = installation != null

    suspend fun load(assets: IrodoriLocalAssets) = withContext(Dispatchers.IO) {
        check(available) { "このビルドには端末内Irodoriが含まれていません" }
        check(assets.model.length() == LOCAL_MODEL_SIZE) { "DeNA 2ステップのQ8モデルを取り込んでください" }
        val command = Command(executable, assets.model, assets.voice())
        gate.withLock {
            if (installation == command && resident.get()?.process?.isAlive == true) return@withLock
            close()
            start(command)
            installation = command
        }
    }

    private suspend fun start(command: Command, register: (Worker) -> Unit = {}): Worker {
        currentCoroutineContext().ensureActive()
        val process = ProcessBuilder(
            command.binary.path, "worker", command.model.path,
            "--threads", "4", "--precision", "int8", "--codec-decoder", "w768-48k",
            "--add-voice", "dock=${command.voice.path}",
        ).redirectError(File("/dev/null")).start()
        val worker = Worker(process, process.inputStream.bufferedReader(Charsets.UTF_8), process.outputStream.bufferedWriter(Charsets.UTF_8))
        resident.set(worker)
        return try {
            register(worker)
            val line = awaitWorkerReady(handshakes, worker::stop) { worker.readLine(30) }
            val ready = Json.parseToJsonElement(line).jsonObject
            check(ready.getValue("type").jsonPrimitive.content == "ready")
            check(ready.getValue("model").jsonObject.getValue("sample_rate").jsonPrimitive.int == 48000)
            worker
        } catch (error: Exception) {
            discard(worker)
            process.waitFor(5, TimeUnit.SECONDS)
            if (error is CancellationException) throw error
            throw IllegalStateException("端末内Irodoriを起動できません", error)
        }
    }

    override fun synthesize(text: String): Flow<SpeechSynthesizer.AudioChunk> = callbackFlow {
        val mine = AtomicReference<Worker?>()
        val task = launch(Dispatchers.IO) {
            try {
                gate.withLock {
                    val command = checkNotNull(installation) { "端末内Irodoriを準備してください" }
                    val register: (Worker) -> Unit = { worker ->
                        mine.set(worker)
                        active.set(worker)
                    }
                    val worker = resident.get()?.takeIf { it.process.isAlive }?.also(register) ?: start(command, register)
                    currentCoroutineContext().ensureActive()
                    check(active.get() === worker) { "端末内Irodoriの処理が停止しました" }
                    require(text.length in 1..4096) { "Irodoriで一度に合成できる文章の長さを超えています" }
                    val request = buildJsonObject {
                        put("type", "synthesize")
                        put("id", "dock")
                        put("text", text)
                        put("voice", "dock")
                        put("seed", 38)
                    }
                    worker.writer.apply { write(request.toString()); newLine(); flush() }
                    var sequence = 0
                    while (true) {
                        val message = Json.parseToJsonElement(worker.readLine(15)).jsonObject
                        check(message.getValue("id").jsonPrimitive.content == "dock")
                        when (message.getValue("type").jsonPrimitive.content) {
                            "chunk" -> {
                                check(message.getValue("seq").jsonPrimitive.int == sequence++)
                                val pcm = Base64.getDecoder().decode(message.getValue("pcm").jsonPrimitive.content)
                                check(pcm.isNotEmpty() && pcm.size <= 96000 && pcm.size % 2 == 0)
                                val samples = ShortArray(pcm.size / 2) { position ->
                                    ((pcm[2 * position].toInt() and 255) or (pcm[2 * position + 1].toInt() shl 8)).toShort()
                                }
                                send(SpeechSynthesizer.AudioChunk(48000, samples))
                            }
                            "end" -> { check(sequence > 0); break }
                            else -> error("端末内Irodoriが音声を合成できません")
                        }
                    }
                    mine.compareAndSet(worker, null)
                    active.compareAndSet(worker, null)
                }
                close()
            } catch (error: Exception) {
                mine.getAndSet(null)?.let(::discard)
                close(error)
            }
        }
        awaitClose {
            task.cancel()
            mine.getAndSet(null)?.let(::discard)
        }
    }.buffer(1)

    private fun discard(worker: Worker) {
        active.compareAndSet(worker, null)
        resident.compareAndSet(worker, null)
        worker.stop()
    }

    override fun cancel() { active.getAndSet(null)?.let(::discard) }
    override fun close() { installation = null; resident.getAndSet(null)?.let(::discard) }
}
