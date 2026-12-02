package app.phone_usb_backup.core

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Drive rotation: two drives used in turn, so one can be kept away from home. Backups go to whichever registered
 * drive is plugged in; these rules only say when to swap. They never stop a backup.
 */
object RotationRule {
    /**
     * The drive to use next, or null when the one in use is fine. [lastGood] holds the date of the last good backup
     * for each registered drive id (null when it never had one); [inUse] is the drive plugged in now, or the one
     * used last. A swap is due when the other drive has gone [swapWeeks] weeks without a backup while the one in
     * use got the newer one. A second drive that never had a backup is due straight away.
     */
    fun swapDue(lastGood: Map<String, LocalDate?>, inUse: String, today: LocalDate, swapWeeks: Int): String? {
        val other = lastGood.keys.firstOrNull { it != inUse } ?: return null
        val ours = lastGood[inUse] ?: return null // the drive in use has no backup yet: keep using it
        val theirs = lastGood[other] ?: return other
        if (theirs.isAfter(ours)) return null // the other drive has the newer backup: this one is the one to fill
        return if (ChronoUnit.DAYS.between(theirs, today) >= swapWeeks.coerceAtLeast(1) * 7L) other else null
    }

    /** Which drive should get the next backup: the one whose last good backup is oldest (never comes first). */
    fun oldest(lastGood: Map<String, LocalDate?>): String? =
        lastGood.entries.minWithOrNull(compareBy(nullsFirst()) { it.value })?.key
}
