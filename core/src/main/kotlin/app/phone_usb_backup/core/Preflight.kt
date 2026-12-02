package app.phone_usb_backup.core

import app.phone_usb_backup.core.crypto.Age
import app.phone_usb_backup.core.fs.SourceFile

enum class FileSystem { FAT32, EXFAT, OTHER, UNKNOWN }

enum class Severity { BLOCK, WARN }

sealed class Issue(val severity: Severity) {
    data class NotEnoughSpace(val needBytes: Long, val freeBytes: Long) : Issue(Severity.BLOCK)
    data class BatteryTooLow(val percent: Int) : Issue(Severity.BLOCK)
    data class BatteryLow(val percent: Int) : Issue(Severity.WARN)
    data class TooLargeForDrive(val files: List<SourceFile>) : Issue(Severity.WARN)
}

/** Checks done before copying anything. A BLOCK issue stops the run; a WARN issue is shown and the run goes on. */
object Preflight {
    const val BATTERY_BLOCK = 15
    const val BATTERY_WARN = 30
    private const val MARGIN_BYTES = 50L * 1024 * 1024

    /**
     * FAT32/exFAT store each file in whole clusters (32-128 KB on big drives), so thousands of small photos take
     * far more room than their sizes add up to: allow about half a large cluster per file.
     */
    const val PER_FILE_BYTES = 64L * 1024

    fun check(plan: BackupPlan, freeBytes: Long?, batteryPercent: Int?, charging: Boolean): List<Issue> {
        val issues = ArrayList<Issue>()
        if (freeBytes != null && plan.bytesToCopy > 0) {
            val need = plan.bytesToCopy + plan.bytesToCopy / 100 + plan.filesToCopy * PER_FILE_BYTES + MARGIN_BYTES
            if (freeBytes < need) issues += Issue.NotEnoughSpace(need, freeBytes)
        }
        if (batteryPercent != null && !charging) {
            if (batteryPercent < BATTERY_BLOCK) issues += Issue.BatteryTooLow(batteryPercent)
            else if (batteryPercent < BATTERY_WARN) issues += Issue.BatteryLow(batteryPercent)
        }
        if (plan.tooLarge.isNotEmpty()) issues += Issue.TooLargeForDrive(plan.tooLarge)
        return issues
    }

    /**
     * FAT32 is the only common drive format with the 4 GB limit; an unknown format is treated as FAT32 to be safe.
     * An [encrypted] copy is bigger than the phone file, so the limit on the phone file's size is lower.
     */
    fun maxFileSize(fs: FileSystem, encrypted: Boolean = false): Long? = when (fs) {
        FileSystem.FAT32, FileSystem.UNKNOWN ->
            BackupPlanner.FAT32_MAX_FILE.let { if (encrypted) it - Age.overhead(it) else it }
        else -> null
    }

    fun fileSystemOf(type: String?): FileSystem = when (type?.lowercase()) {
        null, "" -> FileSystem.UNKNOWN
        "vfat", "fat", "fat32", "msdos" -> FileSystem.FAT32
        "exfat", "sdfat", "texfat" -> FileSystem.EXFAT
        else -> FileSystem.OTHER
    }
}
