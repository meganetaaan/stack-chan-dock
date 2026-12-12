package jp.stackchan.localvoicepoc.speech

import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.security.MessageDigest
import java.util.zip.ZipInputStream

object PttModel {
    const val NAME = "vosk-model-small-ja-0.22"
    private const val BYTES = 49_704_573L
    private const val SHA256 = "efa092d280153a77615e9e0c7d7283e93e600de3d19d3bec686c57ef19d52eac"

    fun install(filesDir: File, input: InputStream) {
        val destination = File(filesDir, NAME)
        check(!destination.exists())
        val stage = Files.createTempDirectory(filesDir.toPath(), "ptt-").toFile()
        try {
            val archive = File(stage, "model.zip")
            val digest = MessageDigest.getInstance("SHA-256")
            archive.outputStream().use { output ->
                val buffer = ByteArray(65536)
                var size = 0L
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    size += count
                    require(size <= BYTES)
                    digest.update(buffer, 0, count)
                    output.write(buffer, 0, count)
                }
                require(size == BYTES && digest.digest().joinToString("") { "%02x".format(it) } == SHA256)
            }
            val model = File(stage, NAME)
            ZipInputStream(archive.inputStream().buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (entry.isDirectory) continue
                    val file = File(stage, entry.name)
                    require(file.canonicalFile.toPath().startsWith(model.canonicalFile.toPath()))
                    file.parentFile!!.mkdirs()
                    file.outputStream().use { zip.copyTo(it) }
                }
            }
            Files.move(model.toPath(), destination.toPath())
        } finally {
            stage.deleteRecursively()
        }
    }
}
