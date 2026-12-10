package app.phone_usb_backup.core.settings

import app.phone_usb_backup.core.ExcludeRules
import java.time.DayOfWeek

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** All app settings. Safe ones the person may change; risky ones need the helper PIN once one is set. */
data class Settings(
    val setupDone: Boolean = false,
    /** Persisted SAF tree URI of the backup drive. */
    val driveUri: String? = null,
    /** The id written in the drive's `.phone-backup-id`. */
    val driveId: String? = null,
    val driveLabel: String? = null,
    /** A second backup drive, used in turn with the first (drive rotation); null when there is only one. */
    val drive2Uri: String? = null,
    val drive2Id: String? = null,
    val drive2Label: String? = null,
    /** With two drives: after this many weeks on one drive, remind to swap to the other. */
    val swapWeeks: Int = 2,
    val phoneName: String = "",
    /** Folders to back up, relative to shared storage. */
    val folders: List<String> = emptyList(),
    val excludes: List<String> = ExcludeRules.DEFAULTS,
    val reminderEnabled: Boolean = true,
    val reminderWeeks: Int = 1,
    val reminderDay: DayOfWeek = DayOfWeek.SUNDAY,
    val largeText: Boolean = false,
    val soundWhenDone: Boolean = true,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    /** Stronger colours and thicker borders. */
    val highContrast: Boolean = false,
    /** Say how a backup or check ended out loud (text to speech). */
    val speakWhenDone: Boolean = false,
    /** Read each copy back from the drive and compare it with the phone file. */
    val verifyCopies: Boolean = true,
    /** Photos from DCIM and Pictures go to `Photos/<year>/<month>/` on the drive; off keeps their phone folders. */
    val sortPhotosByDate: Boolean = true,
    /** Save the contacts (`.vcf`) and the calendar (`.ics`) to the drive at each backup. Off until chosen. */
    val saveContacts: Boolean = false,
    val saveCalendar: Boolean = false,
    /** New copies are encrypted (age) to [ageRecipient] and go to the `<phone> (encrypted)` folder. */
    val encrypt: Boolean = false,
    /** The public key copies are encrypted to (`age1…`); the private key stays on the phone and in [keyFile]. */
    val ageRecipient: String? = null,
    /** The private key locked with the backup password (an age file, Base64), copied to each drive as a key file. */
    val keyFile: String? = null,
    /** The day [keyFile] was made: part of the key file's name on the drive. */
    val keyCreated: String? = null,
    /** PBKDF2 hash of the helper PIN; null = no protection. */
    val pinHash: String? = null,
) {
    val protected: Boolean get() = pinHash != null
    val reminderIntervalDays: Int get() = reminderWeeks.coerceAtLeast(1) * 7

    /** The registered drives: drive A (slot 1) and, with rotation, drive B (slot 2). */
    val drives: List<RegisteredDrive>
        get() = listOfNotNull(
            if (driveUri != null && driveId != null) RegisteredDrive(1, driveUri, driveId, driveLabel) else null,
            if (drive2Uri != null && drive2Id != null) RegisteredDrive(2, drive2Uri, drive2Id, drive2Label) else null,
        )

    val rotating: Boolean get() = drives.size > 1
}

/** A backup drive the helper registered: [slot] 1 is drive A, 2 is drive B. [id] is the id in its marker file. */
data class RegisteredDrive(val slot: Int, val uri: String, val id: String, val label: String?)

/** A plain key=value text form, used for the stored settings and for snapshots. Lists repeat their key. */
object SettingsCodec {
    fun encode(s: Settings): String = buildString {
        fun put(k: String, v: Any?) {
            if (v != null) append(k).append('=').append(esc(v.toString())).append('\n')
        }
        put("setupDone", s.setupDone)
        put("driveUri", s.driveUri)
        put("driveId", s.driveId)
        put("driveLabel", s.driveLabel)
        put("drive2Uri", s.drive2Uri)
        put("drive2Id", s.drive2Id)
        put("drive2Label", s.drive2Label)
        put("swapWeeks", s.swapWeeks)
        put("phoneName", s.phoneName)
        s.folders.forEach { put("folder", it) }
        put("excludes", s.excludes.size)
        s.excludes.forEach { put("exclude", it) }
        put("reminderEnabled", s.reminderEnabled)
        put("reminderWeeks", s.reminderWeeks)
        put("reminderDay", s.reminderDay.name)
        put("largeText", s.largeText)
        put("soundWhenDone", s.soundWhenDone)
        put("theme", s.theme.name)
        put("highContrast", s.highContrast)
        put("speakWhenDone", s.speakWhenDone)
        put("verifyCopies", s.verifyCopies)
        put("sortPhotosByDate", s.sortPhotosByDate)
        put("saveContacts", s.saveContacts)
        put("saveCalendar", s.saveCalendar)
        put("encrypt", s.encrypt)
        put("ageRecipient", s.ageRecipient)
        put("keyFile", s.keyFile)
        put("keyCreated", s.keyCreated)
        put("pinHash", s.pinHash)
    }

    fun decode(text: String?): Settings {
        val d = Settings()
        if (text.isNullOrBlank()) return d
        val single = HashMap<String, String>()
        val folders = ArrayList<String>()
        val excludes = ArrayList<String>()
        for (line in text.lineSequence()) {
            val i = line.indexOf('=')
            if (i <= 0) continue
            val k = line.substring(0, i)
            val v = unesc(line.substring(i + 1))
            when (k) {
                "folder" -> folders += v
                "exclude" -> excludes += v
                else -> single[k] = v
            }
        }
        return Settings(
            setupDone = single["setupDone"]?.toBooleanStrictOrNull() ?: d.setupDone,
            driveUri = single["driveUri"],
            driveId = single["driveId"],
            driveLabel = single["driveLabel"],
            drive2Uri = single["drive2Uri"],
            drive2Id = single["drive2Id"],
            drive2Label = single["drive2Label"],
            swapWeeks = single["swapWeeks"]?.toIntOrNull()?.coerceIn(1, 8) ?: d.swapWeeks,
            phoneName = single["phoneName"] ?: d.phoneName,
            folders = folders,
            excludes = if (single.containsKey("excludes")) excludes else d.excludes,
            reminderEnabled = single["reminderEnabled"]?.toBooleanStrictOrNull() ?: d.reminderEnabled,
            reminderWeeks = single["reminderWeeks"]?.toIntOrNull()?.coerceIn(1, 8) ?: d.reminderWeeks,
            reminderDay = single["reminderDay"]?.let { runCatching { java.time.DayOfWeek.valueOf(it) }.getOrNull() } ?: d.reminderDay,
            largeText = single["largeText"]?.toBooleanStrictOrNull() ?: d.largeText,
            soundWhenDone = single["soundWhenDone"]?.toBooleanStrictOrNull() ?: d.soundWhenDone,
            theme = single["theme"]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: d.theme,
            highContrast = single["highContrast"]?.toBooleanStrictOrNull() ?: d.highContrast,
            speakWhenDone = single["speakWhenDone"]?.toBooleanStrictOrNull() ?: d.speakWhenDone,
            verifyCopies = single["verifyCopies"]?.toBooleanStrictOrNull() ?: d.verifyCopies,
            sortPhotosByDate = single["sortPhotosByDate"]?.toBooleanStrictOrNull() ?: d.sortPhotosByDate,
            saveContacts = single["saveContacts"]?.toBooleanStrictOrNull() ?: d.saveContacts,
            saveCalendar = single["saveCalendar"]?.toBooleanStrictOrNull() ?: d.saveCalendar,
            encrypt = single["encrypt"]?.toBooleanStrictOrNull() ?: d.encrypt,
            ageRecipient = single["ageRecipient"],
            keyFile = single["keyFile"],
            keyCreated = single["keyCreated"],
            pinHash = single["pinHash"],
        )
    }

    private fun esc(s: String) = s.replace("\\", "\\\\").replace("\n", "\\n")

    private fun unesc(s: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < s.length) {
            if (s[i] == '\\' && i + 1 < s.length) {
                sb.append(if (s[i + 1] == 'n') '\n' else s[i + 1])
                i += 2
            } else {
                sb.append(s[i++])
            }
        }
        return sb.toString()
    }
}

enum class RiskyChange { FOLDERS, EXCLUDES, DRIVE, PHONE_NAME, REMINDER_WEAKER, VERIFY_OFF, EXPORT_OFF, ENCRYPTION, PROTECTION_OFF }

/** Tells which changes are risky: they need the helper PIN when protection is on. */
object SettingsGuard {
    fun riskyChanges(old: Settings, new: Settings): Set<RiskyChange> {
        val r = HashSet<RiskyChange>()
        if (old.folders != new.folders) r += RiskyChange.FOLDERS
        if (old.excludes != new.excludes) r += RiskyChange.EXCLUDES
        if (old.driveUri != new.driveUri || old.driveId != new.driveId) r += RiskyChange.DRIVE
        if (old.drive2Uri != new.drive2Uri || old.drive2Id != new.drive2Id) r += RiskyChange.DRIVE
        // The phone name is the backup's folder on the drive: a new name starts a new, full copy.
        if (old.phoneName.isNotBlank() && old.phoneName != new.phoneName) r += RiskyChange.PHONE_NAME
        if ((old.reminderEnabled && !new.reminderEnabled) || new.reminderWeeks > old.reminderWeeks) r += RiskyChange.REMINDER_WEAKER
        if (new.swapWeeks > old.swapWeeks) r += RiskyChange.REMINDER_WEAKER
        if (old.verifyCopies && !new.verifyCopies) r += RiskyChange.VERIFY_OFF
        if ((old.saveContacts && !new.saveContacts) || (old.saveCalendar && !new.saveCalendar)) r += RiskyChange.EXPORT_OFF
        // Switching encryption on or off, or a new key or password: a mistake here can make backups unreadable.
        if (old.encrypt != new.encrypt || old.ageRecipient != new.ageRecipient || old.keyFile != new.keyFile) r += RiskyChange.ENCRYPTION
        if (old.pinHash != null && old.pinHash != new.pinHash) r += RiskyChange.PROTECTION_OFF
        return r
    }

    fun allowed(old: Settings, new: Settings, unlocked: Boolean): Boolean =
        !old.protected || unlocked || riskyChanges(old, new).isEmpty()
}
