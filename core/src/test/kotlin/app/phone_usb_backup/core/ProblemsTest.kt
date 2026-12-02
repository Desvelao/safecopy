package app.phone_usb_backup.core

import java.io.IOException
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProblemsTest {
    @Test
    fun classifiesDriveErrorsFromTheMessageOrItsCauses() {
        assertEquals(Problem.DRIVE_FULL, Problems.classify(IOException("write failed: ENOSPC (No space left on device)"), null))
        assertEquals(Problem.DRIVE_FULL, Problems.classify(RuntimeException("copy", IOException("No space left on device")), 5_000_000))
        assertEquals(Problem.DRIVE_READ_ONLY, Problems.classify(IOException("open failed: EROFS (Read-only file system)"), 5_000_000))
        // No clue in the message, but the drive has almost no room left.
        assertEquals(Problem.DRIVE_FULL, Problems.classify(IOException("write error"), 4_096))
        assertEquals(Problem.UNKNOWN, Problems.classify(IOException("write error"), 5_000_000))
        assertEquals(Problem.UNKNOWN, Problems.classify(IOException(), null))
    }

    @Test
    fun eachProblemHasOneAction() {
        assertEquals(HelpAction.ASK_HELPER, Problem.DRIVE_FULL.action)
        assertEquals(HelpAction.OPEN_FILE_ACCESS, Problem.NO_FILE_ACCESS.action)
        assertEquals(HelpAction.USE_THIS_DRIVE, Problem.NOT_YOUR_DRIVE.action)
        assertEquals(HelpAction.CHARGE, Problem.BATTERY_TOO_LOW.action)
        assertEquals(HelpAction.CONTINUE_LATER, Problem.TIME_LIMIT.action)
    }

    @Test
    fun mainProblemOfARun() {
        fun s(outcome: RunOutcome = RunOutcome.DONE, failed: Int = 0, tooLarge: Int = 0, mismatched: Int = 0, unreadable: Int = 0) =
            RunSummary(outcome, 1, 1, 0, List(failed) { "f$it" }, tooLarge, mismatched = mismatched, unreadableFolders = unreadable)
        assertNull(Problems.of(s()))
        assertNull(Problems.of(s(RunOutcome.CANCELLED)))
        assertEquals(Problem.DRIVE_LOST, Problems.of(s(RunOutcome.DRIVE_LOST, failed = 2)))
        assertEquals(Problem.DRIVE_FULL, Problems.of(s(RunOutcome.DRIVE_FULL)))
        assertEquals(Problem.FOLDERS_UNREADABLE, Problems.of(s(failed = 3, mismatched = 1, unreadable = 1)))
        assertEquals(Problem.COPIES_MISMATCH, Problems.of(s(failed = 2, mismatched = 1)))
        assertEquals(Problem.FILES_NOT_COPIED, Problems.of(s(failed = 1, tooLarge = 1)))
        assertEquals(Problem.TOO_LARGE_FOR_DRIVE, Problems.of(s(tooLarge = 1)))
    }

    @Test
    fun aFullDriveStopsTheRunAndKeepsWhatWasCopied() {
        val source = FakeSource()
        val drive = FakeDrive()
        val layout = DriveLayout("Phone")
        (1..5).forEach { source.put("Documents/$it.txt", "file $it") }
        drive.fullFromWrite = 3
        val index = DriveIndex.parse(null)
        val plan = BackupPlanner.plan(source.all(), index)
        val summary = BackupEngine(source, drive, layout, FakeClock(), ZoneOffset.UTC).run(plan, index, null)
        assertEquals(RunOutcome.DRIVE_FULL, summary.outcome)
        assertEquals(2, summary.copied)
        assertEquals(1, summary.failed.size) // stopped at the first failure, not one failure per remaining file
        assertEquals(2, DriveIndex.parse(drive.text(layout.indexPath)).size)
        assertEquals(Problem.DRIVE_FULL, Problems.of(summary))
    }

    @Test
    fun aMismatchedCopyIsCounted() {
        val source = FakeSource()
        val drive = FakeDrive()
        source.put("Documents/a.txt", "hello")
        drive.corrupt = { it.endsWith(".part") }
        val index = DriveIndex.parse(null)
        val summary = BackupEngine(source, drive, DriveLayout("Phone"), FakeClock(), ZoneOffset.UTC)
            .run(BackupPlanner.plan(source.all(), index), index, null)
        assertEquals(1, summary.mismatched)
        assertEquals(Problem.COPIES_MISMATCH, Problems.of(summary))
    }

    @Test
    fun aMismatchOnADriveWithNoRoomLeftIsAFullDrive() {
        val source = FakeSource()
        val drive = object : FakeDrive() {
            override fun freeBytes(): Long = 0
        }
        source.put("Documents/a.txt", "hello")
        source.put("Documents/b.txt", "world")
        drive.corrupt = { it.endsWith(".part") }
        val index = DriveIndex.parse(null)
        val summary = BackupEngine(source, drive, DriveLayout("Phone"), FakeClock(), ZoneOffset.UTC)
            .run(BackupPlanner.plan(source.all(), index), index, null)
        assertEquals(RunOutcome.DRIVE_FULL, summary.outcome)
        assertEquals(1, summary.failed.size)
        assertEquals(0, summary.mismatched)
    }

    @Test
    fun aReadOnlyDriveEndsTheRunWithItsReason() {
        val source = FakeSource()
        val drive = object : FakeDrive() {
            override fun openWrite(path: String) = throw IOException("Failed to touch $path: java.io.IOException: Read-only file system")
        }
        (1..3).forEach { source.put("Documents/$it.txt", "file $it") }
        val index = DriveIndex.parse(null)
        val e = assertFailsWith<IOException> {
            BackupEngine(source, drive, DriveLayout("Phone"), FakeClock(), ZoneOffset.UTC)
                .run(BackupPlanner.plan(source.all(), index), index, null)
        }
        assertEquals(Problem.DRIVE_READ_ONLY, Problems.classify(e, 5_000_000))
    }

    @Test
    fun anUnfinishedCopyCountsAsRoomForTheNextRun() {
        val source = FakeSource()
        val drive = FakeDrive()
        val layout = DriveLayout("Phone")
        source.put("Documents/big.txt", "x".repeat(1000))
        source.put("Documents/small.txt", "y")
        val engine = BackupEngine(source, drive, layout, FakeClock(), ZoneOffset.UTC)
        val index = DriveIndex.parse(null)
        val plan = BackupPlanner.plan(source.all(), index)
        assertEquals(0, engine.reusableBytes(plan, index))
        // A run killed mid-copy left 600 bytes of big.txt behind; the next run writes the same .part again.
        drive.files["PhoneBackup/Phone/Documents/big.txt.part"] = ByteArray(600)
        assertEquals(600, engine.reusableBytes(plan, index))
        // And it does: the copy completes and no .part is left.
        engine.run(plan, index, null)
        assertEquals(1000, drive.files["PhoneBackup/Phone/Documents/big.txt"]!!.size)
        assertTrue(drive.files.keys.none { it.endsWith(".part") })
    }
}
