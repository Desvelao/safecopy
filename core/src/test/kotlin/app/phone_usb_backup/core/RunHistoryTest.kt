package app.phone_usb_backup.core

import app.phone_usb_backup.core.RunResult.DRIVE_LOST
import app.phone_usb_backup.core.RunResult.FAILED
import app.phone_usb_backup.core.RunResult.INTERRUPTED
import app.phone_usb_backup.core.RunResult.OK
import app.phone_usb_backup.core.RunResult.PARTIAL
import app.phone_usb_backup.core.RunResult.STOPPED
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RunHistoryTest {
    @Test
    fun goodAndStoppedEarly() {
        assertEquals(setOf(OK, PARTIAL), RunResult.entries.filter { it.isGood }.toSet())
        assertEquals(setOf(STOPPED, DRIVE_LOST, INTERRUPTED), RunResult.entries.filter { it.stoppedEarly }.toSet())
    }

    @Test
    fun aStoppedRunIsFinishedLaterOnlyWhenANewerRunCompleted() {
        // Newest first.
        assertEquals(
            listOf(false, false, true, false, true, false),
            RunHistory.finishedLater(listOf(STOPPED, PARTIAL, DRIVE_LOST, FAILED, INTERRUPTED, OK)),
        )
        assertEquals(listOf(false, false), RunHistory.finishedLater(listOf(FAILED, STOPPED)))
    }

    @Test
    fun continueWhenTheLatestRunStoppedEarly() {
        assertTrue(RunHistory.canContinue(listOf(DRIVE_LOST, OK)))
        assertFalse(RunHistory.canContinue(listOf(OK, STOPPED)))
        assertFalse(RunHistory.canContinue(emptyList()))
    }
}
