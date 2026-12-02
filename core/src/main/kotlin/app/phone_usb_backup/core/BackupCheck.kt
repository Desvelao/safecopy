package app.phone_usb_backup.core

import app.phone_usb_backup.core.crypto.DriveReader
import app.phone_usb_backup.core.fs.DriveFs
import app.phone_usb_backup.core.fs.DriveLostException
import app.phone_usb_backup.core.fs.SourceFile
import app.phone_usb_backup.core.fs.SourceFs

/** What a check of the whole backup found. Paths are the files' paths on the drive. */
data class CheckSummary(
    val outcome: RunOutcome,
    val checked: Int,
    val safe: Int,
    val damaged: List<String>,
    val unreadable: List<String>,
) {
    val allSafe: Boolean get() = outcome == RunOutcome.DONE && damaged.isEmpty() && unreadable.isEmpty()
}

/**
 * Reads every file the index points at (old versions of changed files too) and compares it with its checksum.
 * Like the engine, it never changes or removes a file on the drive; it only appends to the index:
 * - a copy made before checksums existed gets its checksum, when the phone still has the same file and the bytes
 *   match (or, when the phone file has changed since, the copy has the right size and is readable);
 * - a broken copy gets a [Checksums.DAMAGED] line, so the next backup copies the file again.
 * Both are appended only for the latest entry of a phone path, so "the last line for a phone path wins" still
 * points at the same file.
 */
class BackupChecker(
    private val source: SourceFs,
    private val drive: DriveFs,
    private val layout: DriveLayout,
    private val clock: Clock,
    /** Opens copies as they were on the phone (decrypts `.age` copies). */
    private val reader: DriveReader = DriveReader(drive),
) {
    private class Cancelled : Exception()

    /** [phoneFiles] are the phone's files by path (from a scan), to check older copies that have no checksum. */
    fun check(
        indexText: String?,
        phoneFiles: Map<String, SourceFile>,
        log: RunLog?,
        isCancelled: () -> Boolean = { false },
        onProgress: (Progress) -> Unit = {},
    ): CheckSummary {
        val latest = DriveIndex.parse(indexText)
        val entries = DriveIndex.parseAll(indexText)
        val bytesTotal = entries.sumOf { it.size }
        val estimator = TimeEstimator(clock).also { it.start() }
        val damaged = ArrayList<String>()
        val unreadable = ArrayList<String>()
        var safe = 0
        var filesDone = 0
        var bytesDone = 0L
        var lastReport = 0L
        var indexEnded = indexText == null || indexText.isEmpty() || indexText.endsWith("\n")

        fun report(name: String?, force: Boolean) {
            val now = clock.now()
            if (!force && now - lastReport < 250) return
            lastReport = now
            onProgress(Progress(entries.size, bytesTotal, filesDone, bytesDone, 0, name, estimator.secondsLeft(bytesDone, bytesTotal, filesDone, entries.size)))
        }

        fun append(entry: IndexEntry) {
            // A pulled cable may have cut the last line short: end it first, so the record is not glued onto it.
            if (!indexEnded) drive.append(layout.indexPath, "\n").also { indexEnded = true }
            drive.append(layout.indexPath, DriveIndex.encode(entry))
        }

        log?.line("Check started: ${entries.size} files on the drive (${RunLog.formatBytes(bytesTotal)})")
        var outcome = RunOutcome.DONE
        try {
            for (e in entries) {
                if (isCancelled()) throw Cancelled()
                val name = e.backupPath.substringAfterLast('/')
                report(name, true)
                val start = bytesDone
                val isLatest = latest[e.phonePath]?.backupPath == e.backupPath
                try {
                    val input = reader.open(e.backupPath)
                    if (input == null) {
                        if (!drive.isAvailable()) throw DriveLostException()
                        unreadable += e.backupPath
                        log?.line("Missing on the drive: ${e.backupPath}")
                    } else {
                        var read = 0L
                        val sum = input.use {
                            Checksums.sha256(it) { n ->
                                read += n
                                bytesDone = start + read
                                if (isCancelled()) throw Cancelled()
                                report(name, false)
                            }
                        }
                        when (verdict(e, sum, read, phoneFiles[e.phonePath])) {
                            Verdict.SAFE -> safe++
                            Verdict.SAFE_NEW_CHECKSUM -> {
                                safe++
                                if (isLatest) append(e.copy(checksum = sum))
                            }
                            Verdict.DAMAGED -> {
                                damaged += e.backupPath
                                log?.line("Damaged on the drive: ${e.backupPath} (from ${e.phonePath})")
                                if (isLatest && e.checksum != Checksums.DAMAGED) append(e.copy(checksum = Checksums.DAMAGED))
                            }
                        }
                    }
                } catch (c: Cancelled) {
                    throw c
                } catch (ex: Exception) {
                    if (ex is DriveLostException || !drive.isAvailable()) throw DriveLostException(ex)
                    unreadable += e.backupPath
                    log?.line("Could not read ${e.backupPath}: ${ex.message ?: ex.javaClass.simpleName}")
                }
                bytesDone = start + e.size
                filesDone++
            }
        } catch (_: Cancelled) {
            outcome = RunOutcome.CANCELLED
            log?.line("Check stopped by the user.")
        } catch (_: DriveLostException) {
            outcome = RunOutcome.DRIVE_LOST
            log?.line("Check stopped: the drive was disconnected.")
        }
        report(null, true)
        log?.line("Check finished: $filesDone checked, $safe safe, ${damaged.size} damaged, ${unreadable.size} could not be read")
        log?.flush()
        return CheckSummary(outcome, filesDone, safe, damaged, unreadable)
    }

    private enum class Verdict { SAFE, SAFE_NEW_CHECKSUM, DAMAGED }

    private fun verdict(e: IndexEntry, sum: String, read: Long, phone: SourceFile?): Verdict {
        if (e.checksum == Checksums.DAMAGED) return Verdict.DAMAGED
        if (Checksums.isChecksum(e.checksum)) return if (sum == e.checksum) Verdict.SAFE else Verdict.DAMAGED
        // Copied before checksums existed.
        if (read != e.size) return Verdict.DAMAGED
        if (phone != null && phone.size == e.size && phone.modified == e.modified) {
            // The phone still has the same file: its bytes tell whether the copy is right.
            val phoneSum = try {
                source.open(e.phonePath).use { Checksums.sha256(it) }
            } catch (_: java.io.IOException) {
                return Verdict.SAFE
            }
            return if (phoneSum == sum) Verdict.SAFE_NEW_CHECKSUM else Verdict.DAMAGED
        }
        // Changed or gone on the phone: the right size and readable is the best there is to go on.
        return Verdict.SAFE_NEW_CHECKSUM
    }
}
