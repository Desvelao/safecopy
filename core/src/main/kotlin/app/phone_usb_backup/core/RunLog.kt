package app.phone_usb_backup.core

import app.phone_usb_backup.core.fs.DriveFs
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * A plain-text log of one run, written to `logs/` on the drive so the history survives a lost phone.
 * Lines are buffered and appended in batches; a failure to write the log never stops the backup.
 */
class RunLog(private val drive: DriveFs, val path: String, private val clock: Clock, private val zone: ZoneId) {
    private val buffer = StringBuilder()
    private var pending = 0

    fun line(text: String) {
        buffer.append(TIME.format(Instant.ofEpochMilli(clock.now()).atZone(zone))).append("  ").append(text).append('\n')
        if (++pending >= 50) flush()
    }

    fun flush() {
        if (buffer.isEmpty()) return
        try {
            drive.append(path, buffer.toString())
        } catch (_: Exception) {
            // The log is a convenience; the index is what matters.
        }
        buffer.clear()
        pending = 0
    }

    companion object {
        private val TIME = DateTimeFormatter.ofPattern("HH:mm:ss")
        private val FILE = DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmm")

        /** `2026-12-02_1015.txt`; a [suffix] tells other kinds of runs apart: `2026-12-02_1015 check.txt`. */
        fun fileName(now: Long, zone: ZoneId, suffix: String = ""): String =
            FILE.format(Instant.ofEpochMilli(now).atZone(zone)) + (if (suffix.isEmpty()) "" else " $suffix") + ".txt"

        fun formatBytes(bytes: Long): String = when {
            bytes >= 1L shl 30 -> String.format(Locale.ROOT, "%.1f GB", bytes / (1L shl 30).toDouble())
            bytes >= 1L shl 20 -> String.format(Locale.ROOT, "%.1f MB", bytes / (1L shl 20).toDouble())
            bytes >= 1L shl 10 -> String.format(Locale.ROOT, "%.0f KB", bytes / (1L shl 10).toDouble())
            else -> "$bytes B"
        }
    }
}
