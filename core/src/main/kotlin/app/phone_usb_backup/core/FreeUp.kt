package app.phone_usb_backup.core

import app.phone_usb_backup.core.fs.DriveFs
import app.phone_usb_backup.core.fs.DriveLostException
import app.phone_usb_backup.core.fs.PhoneFs
import app.phone_usb_backup.core.fs.SourceFile
import java.io.InputStream

/** A phone file whose copy on the drive was checked: it may be deleted from the phone ("Free up space"). */
data class FreeUpFile(val file: SourceFile, val entry: IndexEntry)

/** The files of one phone folder that may be deleted. */
data class FreeUpGroup(val folder: String, val files: List<FreeUpFile>) {
    val bytes: Long get() = files.sumOf { it.file.size }
}

/** How "Free up space" went: files [deleted] and the room they took; [kept] were left because a check failed. */
data class FreeUpResult(val deleted: Int, val freedBytes: Long, val kept: List<String>, val driveLost: Boolean = false)

/**
 * "Free up space": phone files that are safely on the drive. Only the drive's index is read to list them; nothing on
 * the drive is ever changed.
 */
object FreeUp {
    /**
     * The phone files whose latest copy on the drive has a checksum (it was read back when copied, or by a check) and
     * that have not changed since (same size and date), grouped by folder, biggest folder first.
     */
    fun candidates(phoneFiles: Collection<SourceFile>, index: Map<String, IndexEntry>): List<FreeUpGroup> =
        phoneFiles.mapNotNull { f ->
            val e = index[f.path] ?: return@mapNotNull null
            val ok = !Exports.isExport(f.path) && Checksums.isChecksum(e.checksum) && e.size == f.size && e.modified == f.modified
            if (ok) FreeUpFile(f, e) else null
        }.groupBy { it.file.path.substringBeforeLast('/', "") }
            .map { (folder, files) -> FreeUpGroup(folder, files.sortedBy { it.file.path }) }
            .sortedByDescending { it.bytes }
}

/**
 * Deletes chosen phone files, each only after a last check: the phone file still has the checksum the index holds, and
 * so does its copy on the drive, read back in full now. [openDrive] opens a drive file as it was on the phone (it
 * decrypts an encrypted copy).
 */
class FreeUpper(
    private val drive: DriveFs,
    private val phone: PhoneFs,
    private val openDrive: (String) -> InputStream? = drive::openRead,
) {
    enum class Verdict { SAFE, PHONE_CHANGED, COPY_BAD }

    fun verify(f: FreeUpFile): Verdict {
        if (phone.size(f.file.path) != f.file.size) return Verdict.PHONE_CHANGED
        val phoneSum = runCatching { phone.open(f.file.path).use { Checksums.sha256(it) } }.getOrNull()
        if (phoneSum != f.entry.checksum) return Verdict.PHONE_CHANGED
        val driveSum = try {
            openDrive(f.entry.backupPath)?.use { Checksums.sha256(it) }
        } catch (e: DriveLostException) {
            throw e
        } catch (_: Exception) {
            if (!drive.isAvailable()) throw DriveLostException()
            null
        }
        return if (driveSum == f.entry.checksum) Verdict.SAFE else Verdict.COPY_BAD
    }

    /** Checks and deletes [files] one by one; [onDeleted] gets each deleted path (to tell the gallery). */
    fun free(
        files: List<FreeUpFile>,
        isCancelled: () -> Boolean = { false },
        onDeleted: (String) -> Unit = {},
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): FreeUpResult {
        var deleted = 0
        var freed = 0L
        val kept = ArrayList<String>()
        for ((i, f) in files.withIndex()) {
            if (isCancelled()) break
            onProgress(i, files.size)
            val verdict = try {
                verify(f)
            } catch (_: DriveLostException) {
                // Without the drive nothing can be checked: stop, and delete nothing more.
                return FreeUpResult(deleted, freed, kept, driveLost = true)
            }
            if (verdict == Verdict.SAFE && phone.delete(f.file.path)) {
                deleted++
                freed += f.file.size
                onDeleted(f.file.path)
            } else {
                kept += f.file.path
            }
        }
        onProgress(files.size, files.size)
        return FreeUpResult(deleted, freed, kept)
    }
}
