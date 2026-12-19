package jp.stackchan.localvoicepoc.irodori

import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.concurrent.atomic.AtomicReference
import jp.stackchan.localvoicepoc.piper.SpeechSynthesizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

internal const val IRODORI_MODEL = "irodori-tts-v5-pdd2"
internal const val IRODORI_VOICE = "dock"

internal class IrodoriEndpoint(raw: String, private val token: String) {
    private val base = runCatching { URI(raw.trim()) }.getOrNull() ?: error("IrodoriのURLを確認してください")
    private val loopback = base.host in setOf("localhost", "127.0.0.1", "10.0.2.2")

    init {
        require(base.host != null && (base.port == -1 || base.port in 1..65535) && base.rawUserInfo == null && base.rawQuery == null && base.rawFragment == null &&
            (base.rawPath.isNullOrEmpty() || base.rawPath == "/") &&
            (base.scheme == "https" || (base.scheme == "http" && loopback))) {
            "Irodoriの接続先にはHTTPSのサーバーURLを指定してください"
        }
        require(token.none { it.isISOControl() } && (loopback || token.isNotBlank())) {
            "Irodoriの接続にはアクセストークンが必要です"
        }
    }

    fun open(path: String): HttpURLConnection =
        (URL(base.scheme, base.host, base.port, path).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = false
            connectTimeout = 3000
            readTimeout = 8000
            if (token.isNotBlank()) setRequestProperty("Authorization", "Bearer $token")
        }
}

internal class IrodoriSynthesizer : SpeechSynthesizer {
    @Volatile private var endpoint: IrodoriEndpoint? = null
    private val active = AtomicReference<HttpURLConnection?>()
    override val isLoaded get() = endpoint != null

    suspend fun load(url: String, token: String) = withContext(Dispatchers.IO) {
        val candidate = IrodoriEndpoint(url, token)
        val probe = candidate.open("/v1/models/$IRODORI_MODEL")
        try {
            check(probe.responseCode == 200) { "Irodoriのモデルを確認できません（HTTP ${probe.responseCode}）" }
            val voices = probe.inputStream.bufferedReader().use { input ->
                Json.parseToJsonElement(input.readText()).jsonObject["voices"]?.jsonArray
            }
            check(voices?.any { it.jsonPrimitive.content == IRODORI_VOICE } == true) {
                "Irodoriサーバーに dock の声を登録してください"
            }
            endpoint = candidate
        } finally {
            probe.disconnect()
        }
    }

    override fun synthesize(text: String): Flow<SpeechSynthesizer.AudioChunk> = callbackFlow {
        val connection = checkNotNull(endpoint) { "Irodoriに接続してください" }.open("/v1/audio/speech")
        check(active.compareAndSet(null, connection)) { "Irodoriは音声を生成中です" }
        val request = launch(Dispatchers.IO) {
            try {
                val body = buildJsonObject {
                    put("model", IRODORI_MODEL)
                    put("input", text)
                    put("voice", IRODORI_VOICE)
                    put("seed", 38)
                    put("response_format", "pcm")
                    put("sample_rate", 24000)
                }.toString().toByteArray(Charsets.UTF_8)
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.setFixedLengthStreamingMode(body.size)
                connection.outputStream.use { it.write(body) }
                check(connection.responseCode == 200) { "Irodoriで音声を生成できません（HTTP ${connection.responseCode}）" }
                check(connection.getHeaderField("X-Sample-Rate") == "24000") { "Irodoriの音声形式が一致しません" }
                connection.inputStream.use { input ->
                    val pcm = Pcm16Reader()
                    val buffer = ByteArray(4096)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        val samples = pcm.read(buffer, count)
                        if (samples.isNotEmpty()) send(SpeechSynthesizer.AudioChunk(24000, samples))
                    }
                    pcm.finish()
                }
                close()
            } catch (error: Exception) {
                close(error)
            } finally {
                active.compareAndSet(connection, null)
                connection.disconnect()
            }
        }
        awaitClose {
            request.cancel()
            if (active.compareAndSet(connection, null)) disconnectAsync(connection)
        }
    }.buffer(1)

    private fun disconnectAsync(connection: HttpURLConnection) {
        Dispatchers.IO.dispatch(EmptyCoroutineContext) { connection.disconnect() }
    }

    override fun cancel() { active.getAndSet(null)?.let(::disconnectAsync) }
    override fun close() { endpoint = null; cancel() }
}

internal class Pcm16Reader {
    private var low = -1
    private var receivedSample = false

    fun read(bytes: ByteArray, count: Int): ShortArray {
        val samples = ShortArray((count + if (low < 0) 0 else 1) / 2)
        var next = 0
        for (i in 0 until count) {
            if (low < 0) low = bytes[i].toInt() and 255
            else {
                samples[next++] = (low or (bytes[i].toInt() shl 8)).toShort()
                low = -1
                receivedSample = true
            }
        }
        return samples
    }

    fun finish() {
        check(receivedSample && low < 0) { "IrodoriのPCMが空か途中で切れています" }
    }
}
