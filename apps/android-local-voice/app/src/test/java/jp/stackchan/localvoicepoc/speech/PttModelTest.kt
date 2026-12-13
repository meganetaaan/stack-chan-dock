package jp.stackchan.localvoicepoc.speech

import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PttModelTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun damagedZipNeverPublishesPartialModel() {
        assertThrows(IllegalArgumentException::class.java) {
            PttModel.install(temp.root, "truncated".byteInputStream())
        }
        assertTrue(temp.root.listFiles()!!.isEmpty())
        assertFalse(VoskPttRecognizer(temp.root).installed)
    }

    @Test fun officialArchiveInstallsOnce() {
        val zip = System.getenv("VOSK_JA_ZIP")
        assumeNotNull(zip)
        File(zip!!).inputStream().use { PttModel.install(temp.root, it) }
        assertTrue(VoskPttRecognizer(temp.root).installed)
        val model = File(temp.root, PttModel.NAME).resolve("am/final.mdl")
        assertTrue(model.length() > 0)
        assertThrows(IllegalStateException::class.java) {
            PttModel.install(temp.root, byteArrayOf().inputStream())
        }
        assertTrue(model.length() > 0)
    }
}
