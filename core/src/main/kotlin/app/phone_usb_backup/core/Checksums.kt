package app.phone_usb_backup.core

import java.io.InputStream
import java.security.MessageDigest

/**
 * Checksums kept in the index's checksum column: `sha256:<hex>`, or [DAMAGED] when a check found the copy broken
 * (the next backup then copies the file again, leaving the damaged copy where it is).
 */
object Checksums {
    const val PREFIX = "sha256:"
    const val DAMAGED = "damaged"
    private const val BUFFER = 256 * 1024

    /** A real checksum, as opposed to none or the [DAMAGED] mark. */
    fun isChecksum(value: String?): Boolean = value != null && value.startsWith(PREFIX)

    /** Reads [input] to the end. Plain loop: InputStream.readNBytes needs Android 13. */
    fun sha256(input: InputStream, onChunk: (Int) -> Unit = {}): String {
        val h = Hasher()
        val buf = ByteArray(BUFFER)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            h.update(buf, n)
            onChunk(n)
        }
        return h.value()
    }
}

/** SHA-256 over bytes fed in pieces. */
class Hasher {
    private val digest = MessageDigest.getInstance("SHA-256")

    fun update(buf: ByteArray, n: Int) {
        if (n > 0) digest.update(buf, 0, n)
    }

    fun value(): String = Checksums.PREFIX + digest.digest().joinToString("") { "%02x".format(java.util.Locale.ROOT, it) }
}
