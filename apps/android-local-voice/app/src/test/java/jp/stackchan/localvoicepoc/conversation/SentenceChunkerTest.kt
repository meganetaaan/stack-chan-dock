package jp.stackchan.localvoicepoc.conversation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SentenceChunkerTest {
    @Test
    fun emitsCompleteJapaneseSentencesAcrossTokenBoundaries() {
        val chunker = SentenceChunker()
        assertEquals(emptyList<String>(), chunker.push("こんにちは"))
        assertEquals(listOf("こんにちは。"), chunker.push("。今日は"))
        assertEquals(listOf("今日は元気ですか？"), chunker.push("元気ですか？"))
        assertNull(chunker.flush())
    }

    @Test
    fun flushesRemainder() {
        val chunker = SentenceChunker()
        chunker.push("短い返答")
        assertEquals("短い返答", chunker.flush())
    }

    @Test fun countsNormalizedPrefixesAndPrefersPausesOverParticles() {
        val count = { s: String -> s.length * 2 + 1 }
        val splitter = SentenceChunker(tokenCount = count)
        val first = "あ".repeat(14) + "、"
        val rest = "駅まで歩いてから海を見ました。"
        val parts = (first + rest).chunked(3).flatMap(splitter::push)
        assertEquals(listOf(first, rest), parts)
        assertNull(splitter.flush())
    }

    @Test fun keepsSurrogatesIntactAcrossDeltasAndUsesParticleBeforeHardCut() {
        val count = { s: String -> s.codePointCount(0, s.length) * 2 + 1 }
        val splitter = SentenceChunker(tokenCount = count)
        val first = "海".repeat(17) + "を"
        val answer = first + "🌊".repeat(53)
        val parts = answer.chunked(1).flatMap(splitter::push) + listOfNotNull(splitter.flush())
        assertEquals(first, parts.first())
        assertEquals(answer, parts.joinToString(""))
        parts.forEach {
            check(count(it) <= 50)
            check(!it.last().isHighSurrogate())
        }
    }

    @Test fun doesNotApplyCharacterLimitWhenTokensMerge() {
        val splitter = SentenceChunker(tokenCount = { it.replace("abc", "x").length + 1 })
        val answer = "abc".repeat(32) + "。"
        assertEquals(listOf(answer), answer.chunked(2).flatMap(splitter::push))
    }
}
