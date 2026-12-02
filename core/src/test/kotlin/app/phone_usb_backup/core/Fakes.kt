package app.phone_usb_backup.core

import app.phone_usb_backup.core.fs.DriveFs
import app.phone_usb_backup.core.fs.SourceFile
import app.phone_usb_backup.core.fs.SourceFs
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

class FakeClock(var t: Long = 1_764_633_600_000L) : Clock { // 2025-12-02T00:00Z
    override fun now(): Long = t
}

class FakeSource : SourceFs {
    val files = LinkedHashMap<String, Pair<SourceFile, ByteArray>>()

    fun put(path: String, content: String, modified: Long = 1_000L) {
        files[path] = SourceFile(path, content.length.toLong(), modified) to content.toByteArray()
    }

    fun all(): List<SourceFile> = files.values.map { it.first }

    override fun walk(folder: String, skipDir: (String) -> Boolean, onUnreadable: (String) -> Unit, visit: (SourceFile) -> Unit) {
        files.values.map { it.first }.filter { it.path.startsWith("$folder/") }.forEach(visit)
    }

    override fun open(path: String): InputStream = ByteArrayInputStream(files.getValue(path).second)
}

/** Like a FAT32/exFAT drive, names are case-insensitive: `a.txt` and `A.TXT` are the same file. */
open class FakeDrive : DriveFs {
    val files = LinkedHashMap<String, ByteArray>()
    val dirs = HashSet<String>()
    var available = true
    /** Throws on the n-th openWrite (1-based) and then disconnects, like a pulled cable. */
    var failOnWrite = -1
    /** From the n-th openWrite on (1-based), writing fails with ENOSPC while the drive stays connected. */
    var fullFromWrite = -1
    /** Makes appending a record to the index fail while the drive stays connected. */
    var failIndexAppend = false
    /** Makes mkdirs fail while the drive stays connected, like a read-only drive. */
    var readOnly = false
    /** Flips the first byte of what is written to the paths it accepts, like a faulty drive. */
    var corrupt: (String) -> Boolean = { false }
    private var writes = 0

    fun text(path: String) = files[path]?.toString(Charsets.UTF_8)

    private fun check() {
        if (!available) throw IOException("gone")
    }

    override fun isAvailable() = available
    private fun has(path: String) = files.keys.any { it.equals(path, ignoreCase = true) }

    override fun exists(path: String) = has(path) || dirs.any { it.equals(path, ignoreCase = true) }
    override fun mkdirs(path: String) {
        check()
        if (readOnly) throw IOException("read-only")
        var p = path
        while (p.isNotEmpty()) {
            dirs += p
            p = p.substringBeforeLast('/', "")
        }
    }

    override fun openWrite(path: String): OutputStream {
        check()
        if (++writes == failOnWrite) {
            available = false
            files[path] = "half".toByteArray()
            throw IOException("cable pulled")
        }
        if (fullFromWrite in 1..writes) throw IOException("write failed: ENOSPC (No space left on device)")
        return object : ByteArrayOutputStream() {
            override fun close() {
                val bytes = toByteArray()
                if (bytes.isNotEmpty() && corrupt(path)) bytes[0] = (bytes[0].toInt() xor 1).toByte()
                files[path] = bytes
            }
        }
    }

    override fun rename(from: String, newName: String) {
        check()
        val to = from.substringBeforeLast('/') + "/" + newName
        if (has(to)) throw IOException("exists: $to")
        files[to] = files.remove(from) ?: throw IOException("missing $from")
    }

    override fun append(path: String, text: String) {
        check()
        if (failIndexAppend && path.endsWith("/index") && !text.startsWith("#")) throw IOException("write error")
        files[path] = (files[path] ?: ByteArray(0)) + text.toByteArray()
    }

    override fun createText(path: String, text: String) {
        check()
        if (has(path)) throw IOException("exists: $path")
        files[path] = text.toByteArray()
    }

    override fun readText(path: String): String? = text(path)
    override fun openRead(path: String): InputStream? {
        check()
        return files[path]?.let { ByteArrayInputStream(it) }
    }
    override fun freeBytes(): Long? = 1_000_000_000
    override fun size(path: String): Long? = files.entries.firstOrNull { it.key.equals(path, ignoreCase = true) }?.value?.size?.toLong()
}
