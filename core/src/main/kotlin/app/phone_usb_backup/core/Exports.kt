package app.phone_usb_backup.core

import app.phone_usb_backup.core.crypto.DriveReader
import app.phone_usb_backup.core.crypto.FileCodec
import app.phone_usb_backup.core.fs.DriveFs
import java.time.ZoneId

/**
 * Contacts and calendar saved to the drive as `<phone>/Contacts/contacts (yyyy-MM-dd).vcf` and
 * `<phone>/Calendar/calendar (yyyy-MM-dd).ics`. Their index lines use a reserved phone path ([phonePath]) that no
 * real file has (phone paths never start with `/`), so the last line for it is the latest export, the check of
 * the backup covers it and browsing lists it, while the backup planner never sees it.
 */
enum class ExportKind(val phonePath: String, val folder: String, val fileName: String) {
    CONTACTS("/export/contacts", "Contacts", "contacts.vcf"),
    CALENDAR("/export/calendar", "Calendar", "calendar.ics"),
}

sealed interface ExportOutcome {
    data class Written(val path: String) : ExportOutcome

    /** Same contents as the latest export on the drive: nothing written. */
    data object Unchanged : ExportOutcome

    data class Failed(val reason: String) : ExportOutcome {
        /** The phone no longer lets the app read the contacts or the calendar. */
        val noPermission: Boolean get() = reason == NO_PERMISSION
    }

    companion object {
        const val NO_PERMISSION = "no permission"
    }
}

object Exports {
    private const val PREFIX = "/export/"

    fun isExport(phonePath: String): Boolean = phonePath.startsWith(PREFIX)

    /** Where "Copy back to the phone" puts an export: the Download folder, under its name on the drive. */
    fun restorePath(entry: IndexEntry): String = "Download/" + DriveReader.plainName(entry.backupPath.substringAfterLast('/'))
}

/**
 * Writes one export to the drive with the engine's rules: a new dated file only when the contents changed, written
 * as `.part` and renamed, read back when [verify] is on, and its index line appended last. Nothing is overwritten.
 */
class ExportWriter(
    private val drive: DriveFs,
    private val layout: DriveLayout,
    private val clock: Clock,
    private val zone: ZoneId,
    private val codec: FileCodec = FileCodec.PLAIN,
    private val reader: DriveReader = DriveReader(drive),
) {
    fun write(kind: ExportKind, bytes: ByteArray, index: MutableMap<String, IndexEntry>, verify: Boolean, log: RunLog?): ExportOutcome {
        val hasher = Hasher().apply { update(bytes, bytes.size) }
        val checksum = hasher.value()
        // A damaged latest copy has no real checksum, so it never counts as unchanged.
        if (index[kind.phonePath]?.checksum == checksum) {
            log?.line("${kind.folder}: no changes since the last backup")
            return ExportOutcome.Unchanged
        }
        return try {
            val base = "${layout.root}/${kind.folder}/${kind.fileName}"
            val today = clock.now().toLocalDate(zone)
            val target = generateSequence(1) { it + 1 }.map { DriveLayout.withExtension(DriveLayout.datedName(base, today, it), codec.suffix) }.first { !drive.exists(it) }
            drive.mkdirs(target.substringBeforeLast('/'))
            val part = "$target.part"
            codec.wrap(drive.openWrite(part)).use { it.write(bytes) }
            drive.rename(part, target.substringAfterLast('/'))
            if (verify) {
                val onDrive = reader.open(target)?.use { Checksums.sha256(it) }
                if (onDrive != checksum) {
                    // No index line: the next backup writes the export again under a new name.
                    log?.line("${kind.folder}: the copy on the drive does not match: $target")
                    return ExportOutcome.Failed("copy does not match")
                }
            }
            val entry = IndexEntry(kind.phonePath, target, bytes.size.toLong(), clock.now(), checksum)
            drive.append(layout.indexPath, DriveIndex.encode(entry))
            index[kind.phonePath] = entry
            log?.line("${kind.folder} saved: $target")
            ExportOutcome.Written(target)
        } catch (e: java.io.IOException) {
            if (!drive.isAvailable()) throw app.phone_usb_backup.core.fs.DriveLostException(e)
            log?.line("Could not save ${kind.folder.lowercase()}: ${e.message ?: e.javaClass.simpleName}")
            ExportOutcome.Failed(e.message ?: e.javaClass.simpleName)
        }
    }
}
