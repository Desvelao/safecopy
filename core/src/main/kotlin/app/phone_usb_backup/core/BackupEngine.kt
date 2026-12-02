package app.phone_usb_backup.core

import app.phone_usb_backup.core.crypto.DriveReader
import app.phone_usb_backup.core.crypto.FileCodec
import app.phone_usb_backup.core.fs.DriveFs
import app.phone_usb_backup.core.fs.DriveLostException
import app.phone_usb_backup.core.fs.SourceFs
import java.io.IOException
import java.time.ZoneId
import java.util.Locale

enum class RunOutcome {
    DONE, CANCELLED, DRIVE_LOST,

    /** The drive ran out of room: the run stopped, everything copied until then is kept and indexed. */
    DRIVE_FULL,
}

data class RunSummary(
    val outcome: RunOutcome,
    val copied: Int,
    val copiedBytes: Long,
    val alreadyOnDrive: Int,
    val failed: List<String>,
    val skippedTooLarge: Int,
    /** Copied files read back from the drive and found identical to the phone's (0 when checking is off). */
    val verified: Int = 0,
    /** Contacts and calendar, when they are saved too (added after the files are copied). */
    val exports: Map<ExportKind, ExportOutcome> = emptyMap(),
    /** Of [failed]: copies that did not match the phone's file when read back. */
    val mismatched: Int = 0,
    /** Of [failed]: folders on the phone that could not be read (added by the caller, which scans the phone). */
    val unreadableFolders: Int = 0,
)

/**
 * Copies the planned files to the drive. Rules that keep backups safe:
 * - each file is written as `name.part` and renamed only when complete, so a pulled cable never leaves a
 *   half file that looks complete;
 * - nothing on the drive is ever overwritten or deleted: a changed file is kept as a dated copy and any
 *   name already taken gets a number;
 * - the index line is appended right after each rename, so an interrupted run continues where it stopped;
 * - with `verify` on, each copy is read back and compared before its index line is written: a copy that does not
 *   match gets no index line, so the next run copies the file again (to a new name; the bad copy stays);
 * - with encryption, [codec] writes each copy as `name.ext.age` and [reader] decrypts it to read it back: the index
 *   keeps the checksum of the phone's bytes either way.
 */
class BackupEngine(
    private val source: SourceFs,
    private val drive: DriveFs,
    private val layout: DriveLayout,
    private val clock: Clock,
    private val zone: ZoneId,
    private val codec: FileCodec = FileCodec.PLAIN,
    private val reader: DriveReader = DriveReader(drive),
) {
    class Cancelled : Exception()

    private class DriveFull(cause: Throwable) : Exception(cause)

    fun run(
        plan: BackupPlan,
        index: MutableMap<String, IndexEntry>,
        log: RunLog?,
        isCancelled: () -> Boolean = { false },
        verify: Boolean = true,
        onProgress: (Progress) -> Unit = {},
    ): RunSummary {
        val estimator = TimeEstimator(clock).also { it.start() }
        // FAT32/exFAT ignore letter case, so `IMG.JPG` and `img.jpg` are the same name: compare names case-blind.
        val used = index.values.mapTo(HashSet()) { key(it.backupPath) }
        val failed = ArrayList<String>()
        var copied = 0
        var copiedBytes = 0L
        var verified = 0
        var mismatched = 0
        var bytesDone = 0L
        var filesDone = 0
        var lastReport = 0L

        fun report(name: String?, force: Boolean) {
            val now = clock.now()
            if (!force && now - lastReport < 250) return
            lastReport = now
            onProgress(
                Progress(
                    plan.filesToCopy, plan.bytesToCopy, filesDone, bytesDone, plan.alreadyOnDrive, name,
                    estimator.secondsLeft(bytesDone, plan.bytesToCopy, filesDone, plan.filesToCopy),
                ),
            )
        }

        log?.line("Backup started: ${plan.filesToCopy} files to copy (${RunLog.formatBytes(plan.bytesToCopy)}), ${plan.alreadyOnDrive} already on the drive")
        plan.tooLarge.forEach { log?.line("Skipped (too large for this drive, over 4 GB): ${it.path}") }

        var outcome = RunOutcome.DONE
        try {
            drive.mkdirs(layout.root)
            if (!drive.exists(layout.indexPath)) {
                drive.append(layout.indexPath, DriveIndex.HEADER + "\n")
            } else if (!endsWithNewline(layout.indexPath)) {
                // A pulled cable cut the last line short: end it, so the next record is not glued onto it.
                drive.append(layout.indexPath, "\n")
            }
            for (item in plan.items) {
                if (isCancelled()) throw Cancelled()
                val file = item.file
                report(file.name, true)
                val start = bytesDone
                try {
                    val adopted = adoptable(item, used)
                    if (adopted != null) {
                        // A previous run copied this file completely but stopped before writing the index line.
                        val (path, checksum) = adopted
                        val entry = IndexEntry(file.path, path, file.size, file.modified, checksum)
                        drive.append(layout.indexPath, DriveIndex.encode(entry))
                        index[file.path] = entry
                        used += key(path)
                        copied++
                        copiedBytes += file.size
                        // Compared byte for byte with the phone file: as good as reading it back.
                        if (verify) verified++
                        log?.line("Already copied (found after an interrupted run): ${file.path} -> $path")
                        bytesDone = start + file.size
                        filesDone++
                        continue
                    }
                    val target = chooseTarget(item, used)
                    val parent = target.substringBeforeLast('/')
                    drive.mkdirs(parent)
                    val part = "$target.part"
                    val hasher = Hasher()
                    source.open(file.path).use { input ->
                        codec.wrap(drive.openWrite(part)).use { out ->
                            val buf = ByteArray(BUFFER)
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                hasher.update(buf, n)
                                bytesDone += n
                                if (isCancelled()) throw Cancelled()
                                report(file.name, false)
                            }
                        }
                    }
                    drive.rename(part, target.substringAfterLast('/'))
                    used += key(target)
                    val checksum = hasher.value()
                    if (verify) {
                        val onDrive = reader.open(target)?.use { input ->
                            Checksums.sha256(input) { if (isCancelled()) throw Cancelled() }
                        }
                        if (onDrive != checksum) {
                            // No index line: the next run sees this name taken and copies the file again.
                            failed += file.path
                            log?.line("Copy on the drive does not match the phone: ${file.path} -> $target")
                            // A drive that ran out of room can accept the writes and keep only part of them.
                            val free = runCatching { drive.freeBytes() }.getOrNull()
                            if (free != null && free < Problems.FULL_BELOW_BYTES) throw DriveFull(IOException("no space left after the copy"))
                            mismatched++
                            bytesDone = start + file.size
                            filesDone++
                            continue
                        }
                        verified++
                    }
                    val entry = IndexEntry(file.path, target, file.size, file.modified, checksum)
                    drive.append(layout.indexPath, DriveIndex.encode(entry))
                    index[file.path] = entry
                    copied++
                    copiedBytes += file.size
                    log?.line((if (item.kind == ChangeKind.CHANGED) "Copied (changed, kept old copy): " else "Copied: ") + "${file.path} -> $target")
                } catch (e: Cancelled) {
                    throw e
                } catch (e: DriveFull) {
                    throw e
                } catch (e: Exception) {
                    if (e is DriveLostException || !drive.isAvailable()) throw DriveLostException(e)
                    failed += file.path
                    log?.line("Could not copy ${file.path}: ${e.message ?: e.javaClass.simpleName}")
                    // Every next file would fail the same way: stop, and keep what was copied.
                    when (Problems.classify(e, runCatching { drive.freeBytes() }.getOrNull())) {
                        Problem.DRIVE_FULL -> throw DriveFull(e)
                        Problem.DRIVE_READ_ONLY -> throw e // ends the run below; the caller says why
                        else -> {}
                    }
                }
                // Count the planned size, not what was read, so the total adds up even if the file changed.
                bytesDone = start + file.size
                filesDone++
            }
        } catch (_: Cancelled) {
            outcome = RunOutcome.CANCELLED
            log?.line("Stopped by the user. The next backup continues from here.")
        } catch (_: DriveLostException) {
            outcome = RunOutcome.DRIVE_LOST
            log?.line("Stopped: the drive was disconnected.")
        } catch (_: DriveFull) {
            outcome = RunOutcome.DRIVE_FULL
            log?.line("Stopped: the drive is full. Everything copied so far is kept.")
        } catch (e: Exception) {
            // Preparing the drive failed (read-only, full, permission lost): keep the log of what happened.
            if (!drive.isAvailable()) {
                outcome = RunOutcome.DRIVE_LOST
                log?.line("Stopped: the drive was disconnected.")
            } else if (Problems.classify(e, runCatching { drive.freeBytes() }.getOrNull()) == Problem.DRIVE_FULL) {
                outcome = RunOutcome.DRIVE_FULL
                log?.line("Stopped: the drive is full. Everything copied so far is kept.")
            } else {
                log?.line("Stopped: could not prepare the drive: ${e.message ?: e.javaClass.simpleName}")
                // A read-only drive cannot take the log either: still pass on the first error.
                runCatching { log?.flush() }
                throw e
            }
        }
        report(null, true)
        val checked = if (verify) ", $verified checked" else ", checking off"
        log?.line("Finished: $copied copied (${RunLog.formatBytes(copiedBytes)})$checked, ${failed.size} problems, ${plan.tooLarge.size} too large")
        log?.flush()
        return RunSummary(outcome, copied, copiedBytes, plan.alreadyOnDrive, failed, plan.tooLarge.size, verified, mismatched = mismatched)
    }

    /**
     * A file on the drive that is not in the index and has exactly the same bytes as the phone file, found among the
     * names this file would get ([candidates]: the usual name, a numbered name, or today's dated copy): then it is
     * this file, copied by a run that was killed before the index line. The search stops at the first free name,
     * since a copy is always written there. Nothing is overwritten either way; this only avoids a second copy.
     */
    private fun adoptable(item: PlanItem, used: Set<String>): Pair<String, String>? {
        for (c in candidates(item)) {
            if (key(c) in used) continue
            if (!drive.exists(c)) return null
            val checksum = try {
                reader.open(c)?.use { a -> source.open(item.file.path).use { b -> sameBytes(a, b) } }
            } catch (_: java.io.IOException) {
                null
            }
            if (checksum != null) return c to checksum
        }
        return null
    }

    private fun endsWithNewline(path: String): Boolean {
        val input = drive.openRead(path) ?: return true
        var last = -1
        input.use {
            val buf = ByteArray(BUFFER)
            while (true) {
                val n = it.read(buf)
                if (n < 0) break
                if (n > 0) last = buf[n - 1].toInt()
            }
        }
        return last == -1 || last == '\n'.code
    }

    // Plain loops: InputStream.readNBytes and ranged Arrays.equals need Android 13, the app runs on Android 8+.
    /** The checksum of [b] when [a] has exactly the same bytes, else null. */
    private fun sameBytes(a: java.io.InputStream, b: java.io.InputStream): String? {
        val ba = ByteArray(BUFFER)
        val bb = ByteArray(BUFFER)
        val hasher = Hasher()
        while (true) {
            val na = fill(a, ba)
            val nb = fill(b, bb)
            if (na != nb) return null
            if (na == 0) return hasher.value()
            for (i in 0 until na) if (ba[i] != bb[i]) return null
            hasher.update(bb, nb)
        }
    }

    private fun fill(input: java.io.InputStream, buf: ByteArray): Int {
        var n = 0
        while (n < buf.size) {
            val r = input.read(buf, n, buf.size - n)
            if (r < 0) break
            n += r
        }
        return n
    }

    /**
     * Room the run gets back from its own unfinished copies: a run that was stopped mid-file (app closed, phone
     * restarted) leaves `name.part`, and copying that file again writes the same `.part` from the start. The space
     * check before a run adds this to the free space, so a left-over `.part` does not make the drive look full.
     */
    fun reusableBytes(plan: BackupPlan, index: Map<String, IndexEntry>): Long {
        val used = index.values.mapTo(HashSet()) { key(it.backupPath) }
        var total = 0L
        for (item in plan.items) {
            val target = chooseTarget(item, used)
            used += key(target)
            total += drive.size("$target.part") ?: 0
        }
        return total
    }

    private fun chooseTarget(item: PlanItem, used: Set<String>): String =
        candidates(item).first { key(it) !in used && !drive.exists(it) }

    /** The names a file may get, in order: the first free one is used. Endless; callers stop early. */
    private fun candidates(item: PlanItem): Sequence<String> = plainCandidates(item).map { DriveLayout.withExtension(it, codec.suffix) }

    private fun plainCandidates(item: PlanItem): Sequence<String> {
        val prev = item.previous
        // A changed file is kept next to its earlier copy, in the folder this run writes to.
        if (item.kind == ChangeKind.CHANGED && prev != null && prev.backupPath.startsWith("${layout.root}/")) {
            val dir = prev.backupPath.substringBeforeLast('/')
            val base = "$dir/${DriveLayout.safeName(item.file.name)}"
            val today = clock.now().toLocalDate(zone)
            return generateSequence(1) { it + 1 }.map { DriveLayout.datedName(base, today, it) }
        }
        val base = layout.targetFor(item.file, zone)
        return sequenceOf(base) + generateSequence(2) { it + 1 }.map { DriveLayout.numberedName(base, it) }
    }

    private companion object {
        const val BUFFER = 256 * 1024

        fun key(path: String) = path.lowercase(Locale.ROOT)
    }
}
