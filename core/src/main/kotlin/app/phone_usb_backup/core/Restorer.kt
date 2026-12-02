package app.phone_usb_backup.core

import app.phone_usb_backup.core.crypto.DriveReader
import app.phone_usb_backup.core.fs.DriveFs
import app.phone_usb_backup.core.fs.PhoneFs

sealed interface RestoreResult {
    /** Copied to [phonePath]; [renamed] when the original place held a different file, so a new name was used. */
    data class Restored(val phonePath: String, val renamed: Boolean) : RestoreResult

    /** The same file is already on the phone at [phonePath]: nothing was copied. */
    data class AlreadyOnPhone(val phonePath: String) : RestoreResult

    /** The copy on the drive does not match its checksum: nothing was put on the phone. */
    data object Damaged : RestoreResult

    /** The file is no longer on the drive. */
    data object Missing : RestoreResult
}

/**
 * Copies a file from the drive back to the phone, to the folder it was backed up from. Nothing is overwritten:
 * when that place holds a different file, the copy is named `name (restored).ext`. The drive is only read.
 * The copy is written as `.part`, checked against the index checksum when there is one, then renamed; it gets
 * the original date, so the next backup sees the file as already backed up.
 */
class Restorer(private val drive: DriveFs, private val phone: PhoneFs, private val reader: DriveReader = DriveReader(drive)) {
    fun restore(entry: IndexEntry): RestoreResult {
        val expected = entry.checksum
        if (expected == Checksums.DAMAGED) return RestoreResult.Damaged
        var driveSum: String? = expected?.takeIf { Checksums.isChecksum(it) }
        // Contacts and calendar exports have no folder on the phone: they go to Download.
        val original = if (Exports.isExport(entry.phonePath)) Exports.restorePath(entry) else entry.phonePath
        for ((i, target) in candidates(original).withIndex()) {
            val size = phone.size(target)
            if (size == null) return copy(entry, target, renamed = i > 0)
            if (size == entry.size) {
                val sum = driveSum ?: (reader.open(entry.backupPath) ?: return RestoreResult.Missing).use { Checksums.sha256(it) }
                driveSum = sum
                if (phone.open(target).use { Checksums.sha256(it) } == sum) return RestoreResult.AlreadyOnPhone(target)
            }
        }
        error("unreachable")
    }

    private fun copy(entry: IndexEntry, target: String, renamed: Boolean): RestoreResult {
        val input = reader.open(entry.backupPath) ?: return RestoreResult.Missing
        val part = "$target.part"
        val hasher = Hasher()
        try {
            input.use { inp ->
                phone.openWrite(part).use { out ->
                    val buf = ByteArray(256 * 1024)
                    while (true) {
                        val n = inp.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        hasher.update(buf, n)
                    }
                }
            }
            if (Checksums.isChecksum(entry.checksum) && hasher.value() != entry.checksum) {
                phone.delete(part)
                return RestoreResult.Damaged
            }
            phone.rename(part, target)
        } catch (e: Exception) {
            // Only the restore's own unfinished file is removed; nothing else on the phone is touched.
            runCatching { phone.delete(part) }
            throw e
        }
        runCatching { phone.setModified(target, entry.modified) }
        return RestoreResult.Restored(target, renamed)
    }

    /** The original path, then `name (restored).ext`, `name (restored 2).ext`, … Endless; the caller stops early. */
    private fun candidates(path: String): Sequence<String> {
        val dir = path.substringBeforeLast('/', "")
        val name = path.substringAfterLast('/')
        val dot = name.lastIndexOf('.')
        val (base, ext) = if (dot > 0) name.substring(0, dot) to name.substring(dot) else name to ""
        fun at(n: String) = if (dir.isEmpty()) n else "$dir/$n"
        return sequenceOf(path, at("$base (restored)$ext")) + generateSequence(2) { it + 1 }.map { at("$base (restored $it)$ext") }
    }
}
