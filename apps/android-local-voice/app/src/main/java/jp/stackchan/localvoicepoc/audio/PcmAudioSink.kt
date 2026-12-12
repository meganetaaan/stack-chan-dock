package jp.stackchan.localvoicepoc.audio

interface PcmAudioSink {
    val usbOutput: Boolean get() = false
    suspend fun begin(sampleRate: Int)
    suspend fun setCaption(text: String) = Unit
    suspend fun write(samples: ShortArray)
    suspend fun finish()
    suspend fun abort() = stop()
    fun stop()
}
