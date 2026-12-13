package jp.stackchan.localvoicepoc.conversation

/** Incrementally turns streamed LLM text into stable TTS-sized clauses. */
class SentenceChunker(
    private val softLimit: Int = 52,
    private val tokenCount: ((String) -> Int)? = null,
) {
    private val buffer = StringBuilder()

    fun push(delta: String): List<String> {
        if (delta.isEmpty()) return emptyList()
        val completed = mutableListOf<String>()
        delta.forEach { char ->
            if (tokenCount != null) {
                appendForSpeech(char, tokenCount, completed)
                return@forEach
            }
            buffer.append(char)
            when {
                char in TERMINATORS -> drain(completed)
                char == '\n' && buffer.length >= 4 -> drain(completed)
                buffer.length >= softLimit && char in SOFT_BREAKS -> drain(completed)
            }
        }
        return completed
    }

    private fun appendForSpeech(char: Char, count: (String) -> Int, completed: MutableList<String>) {
        if (buffer.isEmpty() && char.isWhitespace()) return
        buffer.append(char)
        if (char.isHighSurrogate()) return
        if (char == '\n') {
            drain(completed)
            return
        }
        // Each candidate is normalized and encoded in full. SentencePiece counts
        // are not additive, especially across LLM deltas and inserted periods.
        while (buffer.isNotBlank() && (buffer.length > 1000 || count(buffer.toString()) > TOKEN_TARGET)) {
            val end = splitPoint(count)
            completed += buffer.substring(0, end).trim()
            buffer.delete(0, end)
        }
        if (char in TERMINATORS) drain(completed)
    }

    private fun splitPoint(count: (String) -> Int): Int {
        var fallback = 0
        var clause = 0
        for (end in buffer.lastIndex downTo 1) {
            val before = buffer[end - 1]
            val after = buffer[end]
            if (before.isHighSurrogate() || after.isLowSurrogate()) continue
            if (after in TERMINATORS || after in SOFT_BREAKS) continue
            val pause = before in SOFT_BREAKS || before.isWhitespace() || before in ".:："
            val decimal = before in ".,，" && end > 1 && buffer[end - 2].isDigit() && after.isDigit()
            val phrase = before in "はがをにへとでもやの" || before in 'ぁ'..'ん' && after in '一'..'鿿'
            if (fallback != 0 && (!pause || decimal) && (!phrase || clause != 0)) continue
            val prefix = buffer.substring(0, end).trim()
            if (prefix.isEmpty() || prefix.length > 1000) continue
            val tokens = count(prefix)
            if (tokens > TOKEN_TARGET) continue
            if (fallback == 0) fallback = end
            if (tokens < TOKEN_TARGET / 2) continue
            if (pause && !decimal) return end
            if (phrase && clause == 0) clause = end
        }
        if (clause != 0) return clause
        if (fallback != 0) return fallback
        // The last character may be punctuation immediately after a full segment.
        val end = buffer.offsetByCodePoints(buffer.length, -1)
        require(end > 0) { "One character exceeds the speech token budget" }
        return end
    }

    fun flush(): String? {
        val value = buffer.toString().trim()
        buffer.clear()
        return value.takeIf(String::isNotEmpty)
    }

    private fun drain(target: MutableList<String>) {
        val value = buffer.toString().trim()
        buffer.clear()
        if (value.isNotEmpty()) target += value
    }

    private companion object {
        const val TOKEN_TARGET = 50
        val TERMINATORS = setOf('。', '！', '？', '!', '?')
        val SOFT_BREAKS = setOf('、', ',', '，', ';', '；')
    }
}
