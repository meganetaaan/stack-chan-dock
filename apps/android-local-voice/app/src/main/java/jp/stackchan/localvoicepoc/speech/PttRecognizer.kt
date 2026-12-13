package jp.stackchan.localvoicepoc.speech

interface PttRecognizer : AutoCloseable {
    fun open(sampleRate: Int): PttStream?
}

interface PttStream : AutoCloseable {
    fun accept(pcm16Le: ByteArray)
    fun finish(): String
}
