package jp.stackchan.localvoicepoc.conversation

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.system.Os
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.URL
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** One app-owned b13435 runtime; the caller verifies the pinned model hashes at import. */
internal class PackagedGemmaRunner(context: Context) {
    private val app = context.applicationContext
    private val lock = Mutex()
    private val generation = AtomicLong()
    private val current = AtomicReference<Child?>()

    data class CheckedModels(val model: File, val projector: File)

    fun supported() = BuildConfigGate.supported()

    // Never use a data class or otherwise expose the key in diagnostics.
    class Ready internal constructor(
        val port: Int,
        private val credential: String,
        private val isCurrent: () -> Boolean,
    ) {
        val url: String get() = "http://127.0.0.1:$port"
        fun isActive() = isCurrent()
        fun key(): String {
            check(isCurrent()) { "Gemma runtime is no longer active" }
            return credential
        }
    }

    enum class Code { UNSUPPORTED, MISSING_RUNTIME, MISSING_MODELS, START_FAILED, EXITED, TIMED_OUT, AUTH_FAILED, STOP_FAILED }
    class Failure(val code: Code) : IOException(code.name)

    // Callers must close their WebSocket when dropping the returned Ready.
    suspend fun start(models: CheckedModels): Ready {
        val request = generation.get()
        return lock.withLock {
            // Catch outside withContext because it can cancel after the child reached Ready.
            var owned: Child? = null
            try {
                withContext(Dispatchers.IO) {
                    checkRequest(request)
                    current.get()?.let { existing ->
                        if (existing.epoch == request && existing.matches(models) && existing.process.isAlive) {
                            existing.ready?.let { return@withContext it }
                        }
                        stopChild(existing)
                    }
                    val child = spawn(request, models)
                    owned = child
                    current.set(child)
                    child.startDrain()
                    checkRequest(request)
                    awaitReady(child)
                    checkRequest(request)
                    Ready(child.port, child.credential) {
                        current.get() === child && generation.get() == request && child.process.isAlive
                    }.also { child.ready = it }
                }
            } catch (e: CancellationException) {
                withContext(NonCancellable + Dispatchers.IO) { owned?.let { stopChild(it) } }
                throw e
            } catch (e: Exception) {
                withContext(NonCancellable + Dispatchers.IO) { owned?.let { stopChild(it) } }
                throw if (e is Failure) e else Failure(Code.START_FAILED)
            }
        }
    }

    /** Invoke on mode switch and owner/session disposal, after canceling active network requests. */
    fun requestStop() {
        generation.incrementAndGet()
        current.get()?.let { child -> runCatching { child.process.outputStream.close() } }
    }

    suspend fun stop() {
        requestStop()
        withContext(NonCancellable + Dispatchers.IO) {
            lock.withLock { current.get()?.let { stopChild(it) } }
        }
    }

    private suspend fun checkRequest(request: Long) {
        currentCoroutineContext().ensureActive()
        if (generation.get() != request) throw CancellationException("Gemma runtime stopped")
    }

    private fun spawn(request: Long, models: CheckedModels): Child {
        if (!BuildConfigGate.supported()) throw Failure(Code.UNSUPPORTED)
        val libdir = File(app.applicationInfo.nativeLibraryDir)
        val launcher = File(libdir, "libdock_llama_server_exec.so")
        val supervisor = File(libdir, "libdock_gemma_supervisor.so")
        if (!launcher.canExecute() || !supervisor.canExecute()) throw Failure(Code.MISSING_RUNTIME)
        val modelBase = app.noBackupFilesDir.canonicalFile
        val model = canonicalModel(models.model, modelBase, "gemma-4-E2B-it-Q4_0.gguf", 2_841_481_184)
        val projector = canonicalModel(models.projector, modelBase, "mmproj-gemma-4-E2B-it-Q8_0.gguf", 557_368_096)
        val port = ServerSocket().use {
            it.bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0))
            it.localPort
        }
        val keyFile = File.createTempFile("causal-gemma-", ".key", app.cacheDir)
        try {
            // createTempFile uses an app-private directory. Set mode before writing anything.
            Os.chmod(keyFile.absolutePath, 0x180) // 0600
            val random = ByteArray(32).also(SecureRandom()::nextBytes)
            val credential = android.util.Base64.encodeToString(random,
                android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING)
            random.fill(0)
            keyFile.writeText("$credential\n")
            val builder = ProcessBuilder(
                supervisor.absolutePath, launcher.absolutePath,
                "--host", "127.0.0.1", "--port", "$port",
                "--api-key-file", keyFile.absolutePath, "--cors-origins", "http://127.0.0.1:$port",
                "--no-slots", "--model", model.absolutePath, "--mmproj", projector.absolutePath,
                "--device", "GPUOpenCL", "-ngl", "99", "--no-mmproj-offload",
                "--parallel", "1", "-c", "2048", "-t", "4", "--temp", "0", "--seed", "17",
                "--reasoning", "off", "--log-timestamps",
            ).directory(app.cacheDir).redirectErrorStream(true)
            builder.environment().apply {
                keys.filter { it.startsWith("LLAMA_ARG_") || it.startsWith("GGML_") || it == "LD_PRELOAD" ||
                    it.startsWith("AIP_") || it.startsWith("ADSP_") }.forEach { remove(it) }
                put("LD_LIBRARY_PATH", libdir.absolutePath)
                put("HOME", app.cacheDir.absolutePath)
                put("TMPDIR", app.cacheDir.absolutePath)
            }
            val process = builder.start()
            return Child(request, process, port, credential, keyFile, models)
        } catch (_: Exception) {
            keyFile.delete()
            throw Failure(Code.START_FAILED)
        }
    }

    private fun canonicalModel(candidate: File, base: File, name: String, size: Long): File {
        val path = candidate.canonicalFile
        if (!path.path.startsWith(base.path + File.separator) ||
            path.name != name || !path.isFile || path.length() != size) throw Failure(Code.MISSING_MODELS)
        return path
    }

    private suspend fun awaitReady(child: Child) {
        val deadline = SystemClock.elapsedRealtime() + 120_000
        while (SystemClock.elapsedRealtime() < deadline) {
            checkRequest(child.epoch)
            if (!child.process.isAlive) throw Failure(Code.EXITED)
            if (child.sawBind) {
                // Health is public and cannot alone prove the server enforced --api-key-file.
                val unauthorized = requestStatus(child.port, "/v1/models", null)
                if (unauthorized in 200..299) throw Failure(Code.AUTH_FAILED)
                if (unauthorized == 401 || unauthorized == 403) {
                    val authenticated = requestStatus(child.port, "/v1/models", child.credential)
                    if (authenticated == 401 || authenticated == 403) throw Failure(Code.AUTH_FAILED)
                    if (authenticated == 200 && child.process.isAlive) {
                        // Native server parsed it; keep ephemeral key only in memory.
                        child.keyFile.delete()
                        return
                    }
                }
            }
            delay(200)
        }
        throw Failure(Code.TIMED_OUT)
    }

    private fun requestStatus(port: Int, path: String, key: String?): Int = try {
        val conn = URL("http://127.0.0.1:$port$path").openConnection(Proxy.NO_PROXY) as HttpURLConnection
        try {
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 500
            conn.readTimeout = 500
            if (key != null) conn.setRequestProperty("Authorization", "Bearer $key")
            conn.responseCode
        } finally {
            conn.disconnect()
        }
    } catch (_: IOException) {
        -1
    }

    private fun stopChild(child: Child) {
        child.ready = null
        child.keyFile.delete()
        runCatching { child.process.outputStream.close() }
        if (child.process.isAlive) {
            if (!child.process.waitFor(2, TimeUnit.SECONDS)) {
                child.process.destroyForcibly()
                if (!child.process.waitFor(2, TimeUnit.SECONDS)) throw Failure(Code.STOP_FAILED)
            }
        }
        runCatching { child.process.inputStream.close() }
        current.compareAndSet(child, null)
    }

    private class Child(
        val epoch: Long,
        val process: Process,
        val port: Int,
        val credential: String,
        val keyFile: File,
        private val models: CheckedModels,
    ) {
        @Volatile var sawBind = false
        var ready: Ready? = null
        fun matches(other: CheckedModels) = models.model == other.model && models.projector == other.projector

        fun startDrain() {
            Thread({
                runCatching {
                    // Drain all native output, retain only an exact b13435 bind sentinel.
                    process.inputStream.bufferedReader().use { input ->
                        input.forEachLine {
                            if (it.endsWith("listening on http://127.0.0.1:$port")) sawBind = true
                        }
                    }
                }
            }, "gemma-native-drain").apply { isDaemon = true }.start()
        }
    }

    // Also gate the caller to opt-in packaged debug mode (see integration note).
    private object BuildConfigGate {
        fun supported() = Build.VERSION.SDK_INT >= 28 && Build.SUPPORTED_ABIS.contains("arm64-v8a")
    }
}
