package app.phone_usb_backup.core

/** How a run ended, as stored in the history. */
enum class RunResult {
    RUNNING, OK, PARTIAL, STOPPED, DRIVE_LOST, INTERRUPTED, FAILED,

    /** Stopped because the drive ran out of room. */
    DRIVE_FULL,
    ;

    /** The backup completed (maybe with a few problems): it counts as "backed up" for freshness and reminders. */
    val isGood: Boolean get() = this == OK || this == PARTIAL

    /** Stopped before the end; the next backup continues from there ("Continue backup"). */
    val stoppedEarly: Boolean get() = this == STOPPED || this == DRIVE_LOST || this == INTERRUPTED
}

/** Rules for reading the list of past runs. */
object RunHistory {
    /**
     * For runs listed newest first: whether each one stopped early and a later (newer) run then completed, so the
     * history can say "Finished later".
     */
    fun finishedLater(newestFirst: List<RunResult>): List<Boolean> {
        var goodSeen = false
        return newestFirst.map { r ->
            val later = r.stoppedEarly && goodSeen
            if (r.isGood) goodSeen = true
            later
        }
    }

    /** The button says "Continue backup" when the latest run stopped early. */
    fun canContinue(newestFirst: List<RunResult>): Boolean = newestFirst.firstOrNull()?.stoppedEarly == true
}
