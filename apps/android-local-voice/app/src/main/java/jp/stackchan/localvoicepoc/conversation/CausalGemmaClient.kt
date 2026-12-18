package jp.stackchan.localvoicepoc.conversation

import android.util.Base64
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.header
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import java.io.File

interface CausalAudioPtt {
    fun reply(frames: Flow<ByteArray>, instructions: String, onAppend: (Int) -> Unit): Flow<String>
}

/** A fresh local audio turn per press; never sends audio to a configurable address. */
internal class CausalGemmaClient(private val endpoint: () -> Endpoint) : CausalAudioPtt, AutoCloseable {
    // Instrumentation can supply the old test-only process; production uses an owned Ready.
    constructor(keyFile: File) : this({
        check(keyFile.isFile && keyFile.length() in 32..65)
        val key = keyFile.readText(Charsets.US_ASCII).trim()
        check(KEY.matches(key))
        Endpoint(35851, key)
    })

    class Endpoint(val port: Int, val key: String) {
        init { require(port in 1..65535) }
    }
    private val client = HttpClient(CIO) {
        followRedirects = false
        install(WebSockets) { maxFrameSize = 64 * 1024L }
    }

    override fun reply(frames: Flow<ByteArray>, instructions: String, onAppend: (Int) -> Unit): Flow<String> = channelFlow {
        try {
            val local = endpoint()
            val origin = "http://127.0.0.1:${local.port}"
            withTimeout(65_000) {
                client.webSocket(urlString = "ws://127.0.0.1:${local.port}/v1/realtime", request = {
                    bearerAuth(local.key)
                    header("Origin", origin)
                }) {
                    suspend fun receiveEvent(): JsonObject {
                        val packet = incoming.receive() as? Frame.Text
                            ?: error("Gemmaから予期しない応答を受け取りました。")
                        val event = JsonParser.parseString(packet.readText()).asJsonObject
                        check(event.type() != "error") { "Gemmaが処理を完了できませんでした。" }
                        return event
                    }
                    suspend fun sendEvent(json: String) { send(Frame.Text(json)) }
                    withTimeout(4_000) {
                        check(receiveEvent().type() == "session.created")
                        val config = JsonParser.parseString(SESSION_CONFIG).asJsonObject
                        config.getAsJsonObject("session").addProperty("instructions", instructions)
                        sendEvent(config.toString())
                        check(receiveEvent().type() == "session.updated")
                    }

                    val chunker = PcmAppendBuffer(PCM_BYTES_PER_CHUNK)
                    suspend fun append(bytes: ByteArray) {
                        val base64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
                        sendEvent("""{"type":"input_audio_buffer.append","audio":"$base64"}""")
                        onAppend(bytes.size)
                    }

                    frames.collect { frame -> chunker.accept(frame) { append(it) } }
                    chunker.finish { append(it) }
                    sendEvent("""{"type":"input_audio_buffer.commit"}""")
                    sendEvent("""{"type":"response.create","response":{"output_modalities":["text"],"max_output_tokens":128}}""")
                    var committed = false
                    var responseCreated = false
                    var emitted = false
                    while (true) {
                        val event = receiveEvent()
                        when (event.type()) {
                            "input_audio_buffer.committed" -> {
                                check(!committed && !responseCreated)
                                committed = true
                            }
                            "response.created" -> {
                                check(committed && !responseCreated)
                                responseCreated = true
                            }
                            "response.output_text.delta" -> {
                                check(responseCreated)
                                val delta = event.get("delta").asString
                                if (delta.isNotBlank()) emitted = true
                                this@channelFlow.send(delta)
                            }
                            "response.done" -> {
                                check(responseCreated && emitted &&
                                    event.getAsJsonObject("response").get("status").asString == "completed")
                                break
                            }
                        }
                    }
                }
            }
        } catch (_: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            error("Gemmaの応答が時間内に届きませんでした。端末内の実行状態を確認してください。")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            error("端末内のGemmaに接続できないか、応答が途中で止まりました。実行状態を確認してください。")
        }
    }

    override fun close() = client.close()

    private fun JsonObject.type(): String? = get("type")?.asString

    private companion object {
        val KEY = Regex("[a-f0-9]{32,64}")
        const val PCM_BYTES_PER_CHUNK = 16_000 * 2 * 240 / 1_000
        const val SESSION_CONFIG =
            """{"type":"session.update","session":{"type":"realtime","output_modalities":["text"],"max_output_tokens":128,"audio":{"input":{"format":{"type":"audio/pcm","rate":16000},"turn_detection":null}}}}"""
    }
}

internal class PcmAppendBuffer(size: Int) {
    private val buffer = ByteArray(size)
    private var used = 0
    private var ended = false

    init { require(size > 0 && size % 2 == 0) }

    suspend fun accept(bytes: ByteArray, append: suspend (ByteArray) -> Unit) {
        check(!ended)
        require(bytes.size % 2 == 0)
        var start = 0
        while (start < bytes.size) {
            val count = minOf(bytes.size - start, buffer.size - used)
            bytes.copyInto(buffer, used, start, start + count)
            used += count
            start += count
            if (used == buffer.size) {
                append(buffer.copyOf())
                used = 0
            }
        }
    }

    suspend fun finish(append: suspend (ByteArray) -> Unit) {
        check(!ended)
        ended = true
        if (used != 0) append(buffer.copyOf(used))
    }
}
