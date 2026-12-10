package app.phone_usb_backup.core

import app.phone_usb_backup.core.fs.SourceFile
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/**
 * The folder layout on the drive, readable on any PC:
 * `PhoneBackup/<phone>/Photos/2026/12/…` (photos from `DCIM` and `Pictures`; with [sortPhotos] off they keep their
 * phone folders, `DCIM/Camera/…`), `Videos/…`, `Downloads/…`, `WhatsApp/…`, `WhatsApp Business/…`, `Other/…`,
 * plus `index` and `logs/`.
 *
 * [base] is the `PhoneBackup` folder relative to the folder picked as the drive: Android 11+ does not let apps pick
 * the top of a drive, so the helper picks (or creates) the `PhoneBackup` folder itself and [base] is empty.
 */
class DriveLayout(phoneName: String, val base: String = BASE, val encrypted: Boolean = false, val sortPhotos: Boolean = true) {
    /** Encrypted backups have their own folder, `<phone> (encrypted)`: the plain one is left as it is. */
    val phoneFolder: String = safeName(phoneName.ifBlank { "Phone" } + if (encrypted) ENCRYPTED_SUFFIX else "")
    val root: String = join(base, phoneFolder)
    val indexPath: String = "$root/index"
    val logsDir: String = "$root/logs"
    val markerPath: String = join(base, MARKER_NAME)

    /** Password-locked key files (`key (yyyy-MM-dd).age`), newest last; none is ever overwritten. */
    val keysDir: String = join(base, KEYS_FOLDER)

    /** How to open encrypted backups on a computer, next to the phone folders. */
    val readmePath: String = join(base, README_NAME)

    /** Where a new file goes, before name clashes are resolved. */
    fun targetFor(file: SourceFile, zone: ZoneId): String {
        val path = file.path.trim('/')
        val rel = relativeTarget(path) ?: run {
            val date = Instant.ofEpochMilli(file.modified).atZone(zone).toLocalDate()
            // Locale.ROOT: the default locale could write the year in non-ASCII digits (e.g. Arabic-Indic).
            String.format(Locale.ROOT, "Photos/%04d/%02d/%s", date.year, date.monthValue, file.name)
        }
        return "$root/" + rel.split('/').joinToString("/") { safeName(it) }
    }

    /**
     * The folder on the drive (below the phone folder) that a backed-up phone [folder] ends up in, for showing it
     * to the person: `Videos` for `Movies`, `Photos/<year>/<month>` for `DCIM` while [sortPhotos] is on. Uses the
     * same rule as [targetFor], so what the screen says is what the backup does.
     */
    fun driveFolderFor(folder: String): String {
        val path = folder.trim('/')
        val rel = relativeTarget("$path/x") ?: return PHOTOS_BY_DATE
        return rel.removeSuffix("/x")
    }

    private fun relativeTarget(path: String): String? {
        WHATSAPP_ROOTS.firstOrNull { path.startsWith("$it/") }?.let { return "WhatsApp/" + path.removePrefix("$it/") }
        // A separate folder, so WhatsApp and WhatsApp Business files with the same name never clash.
        WHATSAPP_BUSINESS_ROOTS.firstOrNull { path.startsWith("$it/") }?.let { return "WhatsApp Business/" + path.removePrefix("$it/") }
        val first = path.substringBefore('/')
        val rest = path.substringAfter('/', "")
        return when (first) {
            "DCIM", "Pictures" -> if (rest.isEmpty()) "Other/$path" else if (sortPhotos) null else path
            "Movies" -> "Videos/$rest"
            "Download" -> "Downloads/$rest"
            "Documents", "Music", "Recordings" -> path
            else -> "Other/$path"
        }
    }

    companion object {
        const val BASE = "PhoneBackup"

        /** How the sorted photo folders are shown to the person (the real folders are `Photos/2026/12`). */
        const val PHOTOS_BY_DATE = "Photos/<year>/<month>"
        const val MARKER_NAME = ".phone-backup-id"
        const val ENCRYPTED_SUFFIX = " (encrypted)"
        const val KEYS_FOLDER = "Backup key"
        const val README_NAME = "How to open encrypted backups.txt"

        /**
         * [pickedPath] is the picked folder's path on its drive ("" = the top of the drive). Picking the top keeps the
         * backups tidy in a `PhoneBackup` folder; a picked folder is used as it is.
         */
        fun baseFor(pickedPath: String): String = if (pickedPath.trim('/').isEmpty()) BASE else ""

        private fun join(a: String, b: String) = if (a.isEmpty()) b else "$a/$b"
        val WHATSAPP_ROOTS = listOf("Android/media/com.whatsapp/WhatsApp/Media", "WhatsApp/Media")
        val WHATSAPP_BUSINESS_ROOTS = listOf("Android/media/com.whatsapp.w4b/WhatsApp Business/Media", "WhatsApp Business/Media")

        private val RESERVED = Regex("CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9]", RegexOption.IGNORE_CASE)
        private val BAD = Regex("""[\\/:*?"<>|\u0000-\u001F]""")

        /** FAT32/exFAT allow 255 characters; this leaves room for the `.part` added while a file is copied. */
        const val MAX_NAME = 250

        /** Makes a name safe on FAT32/exFAT/NTFS. */
        fun safeName(name: String): String {
            var cleaned = name.replace(BAD, "_").trimEnd('.', ' ').ifEmpty { "_" }
            // Windows cannot open files called CON, NUL, COM1… whatever their extension: `con.txt` → `con_.txt`.
            val stem = cleaned.substringBefore('.')
            if (RESERVED.matches(stem)) cleaned = stem + "_" + cleaned.substring(stem.length)
            return fit(cleaned)
        }

        /** Adds [suffix] (`.age`) to the file name in [path], shortening the name so that `.part` still fits. */
        fun withExtension(path: String, suffix: String): String {
            if (suffix.isEmpty()) return path
            val dir = path.substringBeforeLast('/', "")
            val name = fit(path.substringAfterLast('/'), MAX_NAME - suffix.length) + suffix
            return if (dir.isEmpty()) name else "$dir/$name"
        }

        /** Shortens a name that is too long, keeping its extension. */
        private fun fit(name: String, max: Int = MAX_NAME): String {
            if (name.length <= max) return name
            val dot = name.lastIndexOf('.')
            val ext = if (dot > 0 && name.length - dot <= 16) name.substring(dot) else ""
            var end = max - ext.length
            if (Character.isHighSurrogate(name[end - 1])) end-- // never split a character in two
            return name.substring(0, end).trimEnd('.', ' ').ifEmpty { "_" } + ext
        }

        /** `photo.jpg` → `photo (2026-12-02).jpg`; [n] > 1 adds a counter for same-day repeats. */
        fun datedName(path: String, date: LocalDate, n: Int = 1): String =
            withSuffix(path, if (n <= 1) "($date)" else "($date $n)")

        /** `photo.jpg` → `photo (2).jpg`. */
        fun numberedName(path: String, n: Int): String = withSuffix(path, "($n)")

        private fun withSuffix(path: String, suffix: String): String {
            val dir = path.substringBeforeLast('/', "")
            val name = path.substringAfterLast('/')
            val dot = name.lastIndexOf('.')
            val stem = if (dot > 0) name.substring(0, dot) else name
            val ext = if (dot > 0) name.substring(dot) else ""
            // Shorten the stem, not the suffix, so a long name with a date or number still fits.
            var keep = minOf(stem.length, maxOf(1, MAX_NAME - suffix.length - 1 - ext.length))
            if (keep in 2 until stem.length && Character.isHighSurrogate(stem[keep - 1])) keep--
            val newName = "${stem.substring(0, keep)} $suffix$ext"
            return if (dir.isEmpty()) newName else "$dir/$newName"
        }
    }
}
