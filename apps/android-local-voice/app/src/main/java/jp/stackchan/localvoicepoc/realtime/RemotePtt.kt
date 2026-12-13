package jp.stackchan.localvoicepoc.realtime

enum class PttOperation { START, FINISH, CANCEL }

class PttCommand private constructor(
    val operation: PttOperation,
    val turnId: String,
    val session: String,
    val counter: Long,
) {
    companion object {
        private val idPattern = Regex("ptt-([0-9a-f]{8})-([1-9][0-9]{0,9})")

        fun parse(type: String, turnId: String?): PttCommand? {
            val operation = when (type) {
                "ptt.start" -> PttOperation.START
                "ptt.finish" -> PttOperation.FINISH
                "ptt.cancel" -> PttOperation.CANCEL
                else -> return null
            }
            val match = idPattern.matchEntire(turnId ?: return null) ?: return null
            val counter = match.groupValues[2].toLong()
            if (counter > UInt.MAX_VALUE.toLong()) return null
            return PttCommand(operation, turnId, match.groupValues[1], counter)
        }
    }
}

internal class RemotePtt(
    private val start: (String, Long) -> Boolean,
    private val finish: (Long) -> Unit,
    private val cancel: () -> Unit,
) {
    private var generation: Long? = null
    private var session: String? = null
    private var highest = 0L
    private var active: String? = null

    fun connectionChanged(next: Long?) {
        if (generation == next) return
        generation = next
        session = null
        highest = 0
        if (active != null) {
            clearActive()
            cancel()
        }
    }

    fun clearActive() {
        active = null
    }

    fun accept(command: PttCommand, receivedNs: Long, generation: Long) {
        if (this.generation != generation) return
        if (session == null) session = command.session
        if (session != command.session) return
        val fresh = command.counter > highest
        if (fresh) highest = command.counter
        if (command.operation == PttOperation.START) {
            if (fresh && active == null && start(command.turnId, receivedNs)) active = command.turnId
        } else if (active == command.turnId) {
            clearActive()
            if (command.operation == PttOperation.FINISH) finish(receivedNs) else cancel()
        }
    }
}
