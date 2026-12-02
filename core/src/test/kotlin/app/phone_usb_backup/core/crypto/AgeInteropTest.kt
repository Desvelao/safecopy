package app.phone_usb_backup.core.crypto

import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFalse

/**
 * Files for checking against the real `age` tool: this writes a file encrypted to a fixed key and a password-locked key
 * file into build/age-interop; when `age` has left `from-age.age` there (encrypted to the same key), it must open here.
 * `make age-interop` (scripts/age-interop.sh) runs the real tool both ways and sets AGE_INTEROP=1, so missing files fail.
 */
class AgeInteropTest {
    private val dir = File("build/age-interop").apply { mkdirs() }
    private val id = AgeIdentity.generate(SeqRandom(42))
    private val plain = ByteArray(3 * Age.CHUNK + 123) { (it * 31 + 7).toByte() }

    @Test
    fun writesFilesForAge() {
        File(dir, "plain.bin").writeBytes(plain)
        File(dir, "identity.txt").writeText(id.identityFile("2026-12-02"))
        File(dir, "recipient.txt").writeText(id.recipient.toString())
        File(dir, "to-age.age").outputStream().use { out -> Age.encrypt(out, id.recipient, SeqRandom(1)).use { it.write(plain) } }
        File(dir, "key.age").writeBytes(Age.encryptWithPassword(id.identityFile("2026-12-02").toByteArray(), "correct horse", SeqRandom(2)))
    }

    @Test
    fun opensWhatAgeWrote() {
        val required = System.getenv("AGE_INTEROP") == "1"
        val f = File(dir, "from-age.age")
        if (!f.exists()) {
            assertFalse(required, "age did not write from-age.age")
            return
        }
        assertContentEquals(plain, f.inputStream().use { Age.decrypt(it, id).readBytes() })
        val pw = File(dir, "from-age-password.age")
        assertFalse(required && !pw.exists(), "age did not write from-age-password.age")
        if (pw.exists()) assertContentEquals(plain, Age.decryptWithPassword(pw.readBytes(), "correct horse"))
    }
}
