package app.phone_usb_backup.core

import app.phone_usb_backup.core.crypto.DriveReader

/** A folder on the drive, as the browse screen shows it. [path] is relative to the phone's backup folder. */
data class BrowseFolder(val name: String, val path: String, val files: Int)

/** A file on the drive, with the index entry that says where it came from on the phone. */
data class BrowseFile(val name: String, val entry: IndexEntry, val damaged: Boolean, val olderVersion: Boolean)

data class BrowseListing(val folders: List<BrowseFolder>, val files: List<BrowseFile>)

/**
 * The backed-up files of one phone, as a folder tree built from the index (not by listing the drive, which is
 * slow over USB and would also show the index and logs). Old versions of changed files are included.
 */
class DriveBrowser(indexText: String?, private val layout: DriveLayout) {
    private val latest = DriveIndex.parse(indexText)
    private val all: List<Pair<String, IndexEntry>> = DriveIndex.parseAll(indexText).mapNotNull { e ->
        val prefix = layout.root + "/"
        if (e.backupPath.startsWith(prefix)) e.backupPath.removePrefix(prefix) to e else null
    }

    val totalFiles: Int get() = all.size

    /** The folders and files directly inside [folder] ("" = the top). */
    fun list(folder: String): BrowseListing {
        val prefix = if (folder.isEmpty()) "" else "$folder/"
        val counts = LinkedHashMap<String, Int>()
        val files = ArrayList<BrowseFile>()
        for ((rel, e) in all) {
            if (!rel.startsWith(prefix)) continue
            val rest = rel.removePrefix(prefix)
            val slash = rest.indexOf('/')
            if (slash >= 0) {
                val name = rest.substring(0, slash)
                counts[name] = (counts[name] ?: 0) + 1
            } else {
                val olderVersion = latest[e.phonePath]?.backupPath != e.backupPath
                // An encrypted copy is shown by the name it has on the phone (`IMG_1.jpg`, not `IMG_1.jpg.age`).
                files += BrowseFile(DriveReader.plainName(rest), e, e.checksum == Checksums.DAMAGED, olderVersion)
            }
        }
        val folders = counts.map { (name, n) -> BrowseFolder(name, prefix + name, n) }.sortedWith(FOLDER_ORDER)
        return BrowseListing(folders, files.sortedWith(compareByDescending<BrowseFile> { it.entry.modified }.thenBy { it.name.lowercase() }))
    }

    companion object {
        /** Years and months newest first (Photos/2026/12 before 2026/11), other folders by name. */
        private val FOLDER_ORDER = Comparator<BrowseFolder> { a, b ->
            val na = a.name.toIntOrNull()
            val nb = b.name.toIntOrNull()
            when {
                na != null && nb != null -> nb.compareTo(na)
                na != null -> 1
                nb != null -> -1
                else -> a.name.compareTo(b.name, ignoreCase = true)
            }
        }

        private val IMAGE = setOf("jpg", "jpeg", "png", "gif", "webp", "heic", "heif", "bmp")
        private val VIDEO = setOf("mp4", "3gp", "mkv", "webm", "mov", "avi")

        fun isImage(name: String) = DriveReader.plainName(name).substringAfterLast('.', "").lowercase() in IMAGE
        fun isVideo(name: String) = DriveReader.plainName(name).substringAfterLast('.', "").lowercase() in VIDEO
    }
}
