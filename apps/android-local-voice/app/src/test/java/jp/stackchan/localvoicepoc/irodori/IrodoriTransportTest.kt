package jp.stackchan.localvoicepoc.irodori

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertTrue
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class IrodoriTransportTest {
    @Test fun authenticatedHttpStreamsPcmIntoDockChunks() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/models/$IRODORI_MODEL") { exchange ->
            exchange.use {
                val status = if (it.requestHeaders.getFirst("Authorization") == "Bearer test-token") 200 else 401
                val body = """{"voices":["none","dock"]}""".toByteArray()
                it.sendResponseHeaders(status, if (status == 200) body.size.toLong() else -1L)
                if (status == 200) it.responseBody.write(body)
            }
        }
        val posted = AtomicReference<JsonObject>()
        server.createContext("/v1/audio/speech") { exchange ->
            exchange.use {
                if (it.requestHeaders.getFirst("Authorization") != "Bearer test-token") {
                    it.sendResponseHeaders(401, -1)
                    return@use
                }
                posted.set(Json.parseToJsonElement(it.requestBody.bufferedReader().readText()).jsonObject)
                it.responseHeaders.set("X-Sample-Rate", "24000")
                it.sendResponseHeaders(200, 0)
                it.responseBody.use { body ->
                    body.write(byteArrayOf(0x34))
                    body.flush()
                    body.write(byteArrayOf(0x12, -1, -1))
                }
            }
        }
        server.start()
        try {
            IrodoriSynthesizer().use { synth ->
                val url = "http://127.0.0.1:${server.address.port}"
                val denied = runCatching { synth.load(url, "wrong") }
                assertTrue(denied.isFailure)
                assertFalse(synth.isLoaded)
                synth.load(url, "test-token")
                assertTrue(synth.isLoaded)
                val chunks = synth.synthesize("了解です。いま確認します。").toList()
                assertTrue(chunks.all { it.sampleRate == 24000 })
                assertEquals(listOf<Short>(0x1234, -1), chunks.flatMap { it.samples.toList() })
                assertEquals("了解です。いま確認します。", posted.get().getValue("input").jsonPrimitive.content)
                assertEquals(IRODORI_VOICE, posted.get().getValue("voice").jsonPrimitive.content)
                assertFalse(posted.get().containsKey("voice_caption"))
                assertEquals(IRODORI_MODEL, posted.get().getValue("model").jsonPrimitive.content)
            }
        } finally {
            server.stop(0)
        }
    }

    @Test fun pcmKeepsSampleAcrossHttpReadBoundaries() {
        val reader = Pcm16Reader()
        assertArrayEquals(shortArrayOf(), reader.read(byteArrayOf(0x34), 1))
        assertArrayEquals(shortArrayOf(0x1234), reader.read(byteArrayOf(0x12, 0x00), 2))
        assertArrayEquals(shortArrayOf(Short.MIN_VALUE, -1), reader.read(byteArrayOf(-128, -1, -1), 3))
        reader.finish()
    }

    @Test fun pcmRejectsEmptyAndTruncatedResponses() {
        assertThrows(IllegalStateException::class.java) { Pcm16Reader().finish() }
        val reader = Pcm16Reader()
        reader.read(byteArrayOf(1, 2, 3), 3)
        assertThrows(IllegalStateException::class.java) { reader.finish() }
    }

    @Test fun endpointIsExplicitAndDoesNotFollowRedirects() {
        val connection = IrodoriEndpoint("https://tts.example.test:8443/", "test-token").open("/v1/audio/speech")
        assertEquals("https://tts.example.test:8443/v1/audio/speech", connection.url.toString())
        assertFalse(connection.instanceFollowRedirects)
    }

    @Test fun cleartextOffLoopbackAndMissingRemoteTokenAreRejected() {
        assertThrows(IllegalArgumentException::class.java) { IrodoriEndpoint("http://192.168.0.2", "key") }
        assertThrows(IllegalArgumentException::class.java) { IrodoriEndpoint("https://tts.example.test", "") }
        assertThrows(IllegalArgumentException::class.java) { IrodoriEndpoint("https://user:secret@tts.example.test", "key") }
        assertThrows(IllegalArgumentException::class.java) { IrodoriEndpoint("https://tts.example.test/path", "key") }
        assertThrows(IllegalArgumentException::class.java) { IrodoriEndpoint("https://tts.example.test", "key\r\n") }
        assertEquals("http://127.0.0.1:8080/v1/models", IrodoriEndpoint("http://127.0.0.1:8080", "").open("/v1/models").url.toString())
    }
}
