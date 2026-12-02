package app.phone_usb_backup.core

import app.phone_usb_backup.core.fs.DriveFs

/** The `.phone-backup-id` file that tells the app this is the person's own backup drive. */
data class DriveMarker(val id: String, val phone: String, val created: String) {
    fun encode(): String = "$HEADER\nid=$id\nphone=${phone.replace('\n', ' ')}\ncreated=$created\n"

    companion object {
        const val HEADER = "phone-usb-backup drive v1"

        fun parse(text: String?): DriveMarker? {
            if (text == null || !text.startsWith(HEADER)) return null
            val values = text.lines().mapNotNull { line ->
                val i = line.indexOf('=')
                if (i > 0) line.substring(0, i) to line.substring(i + 1) else null
            }.toMap()
            val id = values["id"]?.takeIf { it.isNotBlank() } ?: return null
            return DriveMarker(id, values["phone"].orEmpty(), values["created"].orEmpty())
        }

        /**
         * The marker at [path], or a new one from [make] written there. A marker that is there but cannot be read (cut
         * short when the drive was pulled out) is kept under another name, never overwritten, and a new one is written.
         */
        fun readOrCreate(drive: DriveFs, path: String, make: () -> DriveMarker): DriveMarker {
            parse(drive.readText(path))?.let { return it }
            val dir = path.substringBeforeLast('/', "")
            if (dir.isNotEmpty()) drive.mkdirs(dir)
            if (drive.exists(path)) {
                val name = path.substringAfterLast('/')
                var n = 1
                fun aside() = "$name (unreadable${if (n > 1) " $n" else ""})"
                while (drive.exists(if (dir.isEmpty()) aside() else "$dir/${aside()}")) n++
                drive.rename(path, aside())
            }
            return make().also { drive.createText(path, it.encode()) }
        }

        fun newId(random: RandomSource): String = random.bytes(16).joinToString("") { "%02x".format(it) }
    }
}

enum class DriveCheck { OK, MISSING, NOT_YOURS, NEW_DRIVE }

object DriveIdentity {
    /**
     * OK when the marker matches; NEW_DRIVE when the drive has no marker and nothing was registered yet;
     * NOT_YOURS when it has no marker or another drive's marker.
     */
    fun check(available: Boolean, marker: DriveMarker?, registeredId: String?): DriveCheck =
        check(available, marker, listOfNotNull(registeredId))

    /** The same, with drive rotation: OK when the marker belongs to any of the [registeredIds]. */
    fun check(available: Boolean, marker: DriveMarker?, registeredIds: Collection<String>): DriveCheck = when {
        !available -> DriveCheck.MISSING
        registeredIds.isEmpty() && marker == null -> DriveCheck.NEW_DRIVE
        marker != null && marker.id in registeredIds -> DriveCheck.OK
        else -> DriveCheck.NOT_YOURS
    }
}
