package app.phone_usb_backup.core.settings

import app.phone_usb_backup.core.DriveLayout

/** The friendly folder choices shown to the helper, in display order. */
enum class FolderCategory(val candidates: List<String>, val defaultOn: Boolean = true) {
    CAMERA(listOf("DCIM")),
    PICTURES(listOf("Pictures")),
    WHATSAPP(DriveLayout.WHATSAPP_ROOTS),
    WHATSAPP_BUSINESS(DriveLayout.WHATSAPP_BUSINESS_ROOTS),
    DOWNLOADS(listOf("Download")),
    DOCUMENTS(listOf("Documents")),
    MOVIES(listOf("Movies")),
    RECORDINGS(listOf("Recordings")),
    MUSIC(listOf("Music")),
    ;

    companion object {
        /** The folders checked on first run: every default folder that exists on this phone. */
        fun defaults(exists: (String) -> Boolean): List<String> =
            entries.filter { it.defaultOn }.flatMap { c -> c.candidates.filter(exists) }

        /** The category a folder belongs to, or null for a folder the helper added. */
        fun of(folder: String): FolderCategory? = entries.firstOrNull { folder in it.candidates }
    }
}
