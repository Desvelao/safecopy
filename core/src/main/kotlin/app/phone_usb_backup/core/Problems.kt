package app.phone_usb_backup.core

/**
 * Everything that can stop or spoil a backup, a check or a restore, as the person sees it. The app gives each one a
 * single plain sentence and exactly one [HelpAction], so the person always knows the next step.
 */
enum class Problem(val action: HelpAction) {
    /** The backup drive is not plugged in (or Android lost access to it). */
    DRIVE_MISSING(HelpAction.TRY_AGAIN),

    /** A different drive is plugged in. */
    NOT_YOUR_DRIVE(HelpAction.USE_THIS_DRIVE),

    /** No drive is registered yet and the plugged-in one is new: the helper has to choose it. */
    NEW_DRIVE(HelpAction.USE_THIS_DRIVE),

    /** The drive was unplugged during the run. */
    DRIVE_LOST(HelpAction.TRY_AGAIN),

    /** The drive ran out of room during the run (the space check before it could not foresee it). */
    DRIVE_FULL(HelpAction.ASK_HELPER),

    /** The drive refuses writing (write-protect switch, or a damaged file system). */
    DRIVE_READ_ONLY(HelpAction.ASK_HELPER),

    /** The space check before the run found the drive too small. */
    NOT_ENOUGH_SPACE(HelpAction.ASK_HELPER),

    BATTERY_TOO_LOW(HelpAction.CHARGE),
    BATTERY_LOW(HelpAction.CHARGE),

    /** Backups are encrypted but this phone no longer has the key (app data cleared): it needs the backup password. */
    KEY_NEEDED(HelpAction.ENTER_PASSWORD),

    /** The app is no longer allowed to read the phone's files. */
    NO_FILE_ACCESS(HelpAction.OPEN_FILE_ACCESS),

    /** Some folders on the phone could not be read. */
    FOLDERS_UNREADABLE(HelpAction.ASK_HELPER),

    /** Some copies did not match the phone's files when read back: they are copied again next time. */
    COPIES_MISMATCH(HelpAction.TRY_AGAIN),

    /** Some files could not be copied, for no clearer reason. */
    FILES_NOT_COPIED(HelpAction.TRY_AGAIN),

    /** Files over 4 GB left out because the drive is FAT32. */
    TOO_LARGE_FOR_DRIVE(HelpAction.ASK_HELPER),

    /** Android's daily limit for long copies (Android 15+) paused the run. */
    TIME_LIMIT(HelpAction.CONTINUE_LATER),

    /** Android refused to start the backup. */
    START_REFUSED(HelpAction.TRY_AGAIN),

    /** The app was closed or the phone restarted during the run. */
    INTERRUPTED(HelpAction.TRY_AGAIN),

    UNKNOWN(HelpAction.TRY_AGAIN),
}

/** The one thing the person can do about a [Problem]; each becomes one button. */
enum class HelpAction {
    /** Run again (after plugging the drive back in). */
    TRY_AGAIN,

    /** Plug in the charger: nothing to press, the button only closes the message. */
    CHARGE,

    /** Open Android's screen to allow the app to read the phone's files. */
    OPEN_FILE_ACCESS,

    /** Open the settings to choose this drive (needs the helper PIN when protection is on). */
    USE_THIS_DRIVE,

    /** Nothing the person can fix: the sentence says what to tell the helper; the button closes the message. */
    ASK_HELPER,

    /** Nothing is lost; the button closes the message and the next run continues. */
    CONTINUE_LATER,

    /** Ask for the backup password (helper), which unlocks the key file. */
    ENTER_PASSWORD,
}

object Problems {
    /** Below this much free room, a failed write is taken as "the drive is full". */
    const val FULL_BELOW_BYTES = 1L shl 20

    /**
     * Tells what an error while writing to the drive means. Android reports both cases with the error name from the
     * kernel (`ENOSPC`, `EROFS`) somewhere in the message of the exception or one of its causes.
     */
    fun classify(e: Throwable, freeBytes: Long?): Problem {
        val messages = generateSequence(e) { it.cause.takeIf { c -> c !== it } }.take(8).mapNotNull { it.message }.toList()
        fun has(vararg words: String) = messages.any { m -> words.any { m.contains(it, ignoreCase = true) } }
        return when {
            has("ENOSPC", "No space left") -> Problem.DRIVE_FULL
            has("EROFS", "Read-only file system") -> Problem.DRIVE_READ_ONLY
            freeBytes != null && freeBytes < FULL_BELOW_BYTES -> Problem.DRIVE_FULL
            else -> Problem.UNKNOWN
        }
    }

    /** The main problem of a backup run that ended, or null when it went fine. The most useful one wins. */
    fun of(s: RunSummary): Problem? = when {
        s.outcome == RunOutcome.DRIVE_LOST -> Problem.DRIVE_LOST
        s.outcome == RunOutcome.DRIVE_FULL -> Problem.DRIVE_FULL
        s.outcome == RunOutcome.CANCELLED -> null
        s.unreadableFolders > 0 -> Problem.FOLDERS_UNREADABLE
        s.mismatched > 0 -> Problem.COPIES_MISMATCH
        s.failed.isNotEmpty() -> Problem.FILES_NOT_COPIED
        s.skippedTooLarge > 0 -> Problem.TOO_LARGE_FOR_DRIVE
        else -> null
    }
}
