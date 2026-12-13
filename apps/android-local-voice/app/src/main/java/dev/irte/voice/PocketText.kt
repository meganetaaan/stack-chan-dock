package dev.irte.voice

import org.json.JSONObject

/** Japanese normalization shared by the streaming splitter and the ONNX input. */
class PocketText(private val replacements:JSONObject,private val encode:(String)->IntArray) {
    // Java's (?U) flag is rejected by Android's ICU regex engine. Spell out the
    // same Unicode White_Space set so normalization and word counts agree.
    private val whitespace=Regex("[\\u0009-\\u000d\\u0020\\u0085\\u00a0\\u1680\\u2000-\\u200a\\u2028\\u2029\\u202f\\u205f\\u3000]+")
    data class Chunk(val text:String,val tokens:LongArray,val framesAfterEos:Int,val maxFrames:Int)
    private fun normalize(text:String):String {
        val mapped=buildString {for(c in text){val key=c.toString();append(if(replacements.has(key))replacements.getString(key) else key)}}
        var value=mapped.trim().split(whitespace).joinToString(" ").trim().replace(Regex("([.!?…])\\s*[,;:]"),"$1").replace(';',',')
        require(value.isNotEmpty()){ "Text is empty after Japanese normalization" }
        if(value.last() !in ".!?…")value=if(value.last() in ",:—–-")value.trimEnd {it in ",:—–- "}+"." else value+"."
        return value
    }

    fun tokenCount(source: String): Int = encode(normalize(source)).size

    fun prepare(source: String): Chunk {
        val prepared = normalize(source)
        val ids = encode(prepared)
        require(ids.size in 1..96) { "Pocket expects 1 to 96 Japanese tokens per segment" }
        require(ids.all { it in 0..3999 })
        return Chunk(
            prepared,
            LongArray(ids.size) { ids[it].toLong() },
            if (prepared.split(whitespace).size <= 4) 5 else 3,
            kotlin.math.ceil((ids.size / 3.0 + 2) * 12.5).toInt(),
        )
    }
}
