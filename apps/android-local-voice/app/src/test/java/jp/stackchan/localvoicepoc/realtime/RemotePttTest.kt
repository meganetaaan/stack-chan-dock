package jp.stackchan.localvoicepoc.realtime

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

class RemotePttTest {
    private val actions = mutableListOf<String>()
    private var busy = false
    private val ptt = RemotePtt(
        start = { id, receivedNs -> assertEquals(123L, receivedNs); (!busy).also { if (it) actions += id } },
        finish = { actions += "finish@$it" },
        cancel = { actions += "cancel" },
    ).apply { connectionChanged(1L) }

    private fun send(type: String, id: Int, generation: Long = 1L, session: String = "aabbccdd") {
        val command = checkNotNull(PttCommand.parse("ptt.$type", "ptt-$session-$id"))
        ptt.accept(command, 123L, generation)
    }

    @Test
    fun sharedButtonEventsFinishOneTurnAndCancelTheNext() {
        val fixture = checkNotNull(javaClass.classLoader?.getResourceAsStream("ptt-vectors.json"))
            .bufferedReader().use { Json.parseToJsonElement(it.readText()).jsonObject }
        fixture.getValue("events").jsonArray.forEach { event ->
            val routed = StackChanApplicationEventCodec.route(event.toString()) as RoutedStackChanEvent.Ptt
            ptt.accept(routed.command, 123L, 1L)
        }
        assertEquals(listOf("ptt-a1b2c3d4-1", "finish@123", "ptt-a1b2c3d4-2", "cancel"), actions)
    }

    @Test
    fun rapidPressAndDelayedEdgesCannotCommitOrCancelAnotherTurn() {
        send("start", 1)
        send("start", 1)
        send("start", 2)
        send("finish", 2)
        send("finish", 1)
        send("finish", 1)
        send("start", 2)
        send("start", 3)
        send("cancel", 1)
        send("finish", 1)
        send("finish", 3, session = "11111111")
        send("cancel", 3)
        send("finish", 3)
        assertEquals(listOf("ptt-aabbccdd-1", "finish@123", "ptt-aabbccdd-3", "cancel"), actions)
    }

    @Test
    fun refusedOrAbortedPressCannotBeReplayedAfterLocalStateChanges() {
        busy = true
        send("start", 1)
        busy = false
        send("start", 1)
        send("finish", 2)
        send("start", 2)
        send("start", 3)
        ptt.clearActive()
        send("finish", 3)
        send("cancel", 3)
        send("start", 3)
        assertEquals(listOf("ptt-aabbccdd-3"), actions)
    }

    @Test
    fun disconnectCancelsOnceAndDropsBufferedEventsAcrossConnections() {
        send("start", 1)
        ptt.connectionChanged(null)
        ptt.connectionChanged(null)
        send("start", 2)
        ptt.connectionChanged(2L)
        send("start", 2)
        send("start", 1, 2L, "11223344")
        send("cancel", 1)
        send("finish", 1, 2L, "11223344")
        ptt.connectionChanged(null)
        assertEquals(listOf("ptt-aabbccdd-1", "cancel", "ptt-11223344-1", "finish@123"), actions)
    }

    @Test
    fun invalidButtonMessagesAreNeverRoutedToRealtimeOrAudio() {
        val valid = """{"schema":"stackchan.event.v1","type":"ptt.start","turnId":"ptt-aabbccdd-1","source":"button"}"""
        listOf(
            valid.replace("button", "headTouch"),
            valid.replace("ptt.start", "ptt.toggle"),
            valid.replace("turnId", "requestId"),
            valid.replace("aabbccdd", "abcdefgh"),
            valid.replace("-1", "-0"),
            valid.replace("-1", "-01"),
            valid.replace("-1", "-4294967296"),
        ).forEach {
            assertEquals(RoutedStackChanEvent.UnsupportedApplication, StackChanApplicationEventCodec.route(it))
        }
    }
}
