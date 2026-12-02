package app.phone_usb_backup.core

import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BackupEngineTest {
    private val clock = FakeClock()
    private val source = FakeSource()
    private val drive = FakeDrive()
    private val layout = DriveLayout("Phone")
    private val engine = BackupEngine(source, drive, layout, clock, ZoneOffset.UTC)

    private fun index() = DriveIndex.parse(drive.text(layout.indexPath))

    private fun runOnce(cancelAfter: Int = -1): RunSummary {
        val idx = index()
        val plan = BackupPlanner.plan(source.all(), idx)
        var n = 0
        return engine.run(plan, idx, null, isCancelled = { cancelAfter >= 0 && n++ >= cancelAfter })
    }

    @Test
    fun copiesNewFilesAndSkipsUnchanged() {
        source.put("Documents/a.txt", "hello")
        source.put("Download/b.txt", "world")
        val first = runOnce()
        assertEquals(RunOutcome.DONE, first.outcome)
        assertEquals(2, first.copied)
        assertEquals("hello", drive.text("PhoneBackup/Phone/Documents/a.txt"))
        assertEquals("world", drive.text("PhoneBackup/Phone/Downloads/b.txt"))
        assertTrue(drive.files.keys.none { it.endsWith(".part") })
        assertTrue(drive.text(layout.indexPath)!!.startsWith(DriveIndex.HEADER))

        val second = runOnce()
        assertEquals(0, second.copied)
        assertEquals(2, second.alreadyOnDrive)
    }

    @Test
    fun fileUnderHashFolderIsFoundOnTheNextRun() {
        source.put("#Archive/a.pdf", "pdf")
        assertEquals(1, runOnce().copied)
        val second = runOnce()
        assertEquals(0, second.copied)
        assertEquals(1, second.alreadyOnDrive)
    }

    @Test
    fun changedFileIsKeptAsDatedCopyAndOriginalStays() {
        source.put("Documents/a.txt", "v1", modified = 1)
        runOnce()
        source.put("Documents/a.txt", "version 2", modified = 2)
        val plan = BackupPlanner.plan(source.all(), index())
        assertEquals(ChangeKind.CHANGED, plan.items.single().kind)
        runOnce()
        assertEquals("v1", drive.text("PhoneBackup/Phone/Documents/a.txt"))
        assertEquals("version 2", drive.text("PhoneBackup/Phone/Documents/a (2025-12-02).txt"))
        assertEquals("PhoneBackup/Phone/Documents/a (2025-12-02).txt", index()["Documents/a.txt"]!!.backupPath)

        source.put("Documents/a.txt", "v3", modified = 3)
        runOnce()
        assertEquals("v3", drive.text("PhoneBackup/Phone/Documents/a (2025-12-02 2).txt"))
        assertEquals("version 2", drive.text("PhoneBackup/Phone/Documents/a (2025-12-02).txt"))
    }

    @Test
    fun neverOverwritesAFileAlreadyOnTheDrive() {
        drive.files["PhoneBackup/Phone/Documents/a.txt"] = "someone else's".toByteArray()
        source.put("Documents/a.txt", "mine")
        runOnce()
        assertEquals("someone else's", drive.text("PhoneBackup/Phone/Documents/a.txt"))
        assertEquals("mine", drive.text("PhoneBackup/Phone/Documents/a (2).txt"))
    }

    @Test
    fun identicalFileLeftByAKilledRunIsAdoptedNotDuplicated() {
        source.put("Documents/a.txt", "mine")
        // Killed after the rename but before the index line was written.
        drive.files["PhoneBackup/Phone/Documents/a.txt"] = "mine".toByteArray()
        runOnce()
        assertFalse(drive.exists("PhoneBackup/Phone/Documents/a (2).txt"))
        assertEquals("PhoneBackup/Phone/Documents/a.txt", index()["Documents/a.txt"]!!.backupPath)
    }

    @Test
    fun interruptedNumberedAndDatedCopiesAreAdoptedNotDuplicated() {
        drive.files["PhoneBackup/Phone/Documents/a.txt"] = "someone else's".toByteArray()
        source.put("Documents/a.txt", "mine")
        // Killed after renaming the numbered copy, before its index line.
        drive.files["PhoneBackup/Phone/Documents/a (2).txt"] = "mine".toByteArray()
        runOnce()
        assertFalse(drive.exists("PhoneBackup/Phone/Documents/a (3).txt"))
        assertEquals("PhoneBackup/Phone/Documents/a (2).txt", index()["Documents/a.txt"]!!.backupPath)

        source.put("Documents/a.txt", "changed", modified = 5)
        // Killed again: the dated copy is there, its index line is not.
        drive.files["PhoneBackup/Phone/Documents/a (2025-12-02).txt"] = "changed".toByteArray()
        runOnce()
        assertFalse(drive.exists("PhoneBackup/Phone/Documents/a (2025-12-02 2).txt"))
        assertEquals("PhoneBackup/Phone/Documents/a (2025-12-02).txt", index()["Documents/a.txt"]!!.backupPath)
        assertEquals("mine", drive.text("PhoneBackup/Phone/Documents/a (2).txt"))
    }

    @Test
    fun sameNameFromTwoFoldersBothKept() {
        source.put("DCIM/Camera/IMG.jpg", "cam", modified = clock.t)
        source.put("Pictures/Other/IMG.jpg", "pic", modified = clock.t)
        runOnce()
        assertEquals("cam", drive.text("PhoneBackup/Phone/Photos/2025/12/IMG.jpg"))
        assertEquals("pic", drive.text("PhoneBackup/Phone/Photos/2025/12/IMG (2).jpg"))
    }

    @Test
    fun namesDifferingOnlyInCaseDoNotClashOnTheDrive() {
        source.put("DCIM/Camera/IMG_1.JPG", "cam", modified = clock.t)
        source.put("Pictures/x/img_1.jpg", "pic", modified = clock.t)
        val summary = runOnce()
        assertEquals(2, summary.copied)
        assertTrue(summary.failed.isEmpty())
        assertEquals("cam", drive.text("PhoneBackup/Phone/Photos/2025/12/IMG_1.JPG"))
        assertEquals("pic", drive.text("PhoneBackup/Phone/Photos/2025/12/img_1 (2).jpg"))
        assertEquals(0, runOnce().copied)
    }

    @Test
    fun pulledCableStopsAndResumeFinishesWithoutDuplicates() {
        (1..5).forEach { source.put("Documents/f$it.txt", "content $it") }
        drive.failOnWrite = 3
        val first = runOnce()
        assertEquals(RunOutcome.DRIVE_LOST, first.outcome)
        assertEquals(2, first.copied)
        // The half-written file stays a .part and never looks complete.
        assertFalse(drive.exists("PhoneBackup/Phone/Documents/f3.txt"))
        assertTrue(drive.exists("PhoneBackup/Phone/Documents/f3.txt.part"))

        drive.available = true
        drive.failOnWrite = -1
        val second = runOnce()
        assertEquals(RunOutcome.DONE, second.outcome)
        assertEquals(3, second.copied)
        assertEquals(2, second.alreadyOnDrive)
        (1..5).forEach { assertEquals("content $it", drive.text("PhoneBackup/Phone/Documents/f$it.txt")) }
        assertTrue(drive.files.keys.none { it.endsWith(".part") })
        assertEquals(5, index().size)
    }

    @Test
    fun recordAfterATornIndexLineIsNotLost() {
        source.put("Documents/a.txt", "a")
        runOnce()
        // The cable was pulled while the next line was being appended.
        drive.append(layout.indexPath, "Documents/b.txt\tPhoneBackup/Pho")
        source.put("Documents/c.txt", "c")
        runOnce()
        val idx = index()
        assertEquals("PhoneBackup/Phone/Documents/c.txt", idx["Documents/c.txt"]?.backupPath)
        assertTrue(drive.text(layout.indexPath)!!.endsWith("\n"))
        assertEquals(0, runOnce().copied)
    }

    @Test
    fun cancelLeavesAValidIndex() {
        (1..4).forEach { source.put("Documents/f$it.txt", "c$it") }
        val first = runOnce(cancelAfter = 2)
        assertEquals(RunOutcome.CANCELLED, first.outcome)
        val second = runOnce()
        assertEquals(4, first.copied + second.copied)
        assertEquals(4, index().size)
    }

    @Test
    fun tooLargeFilesAreSkippedOnFat32() {
        source.put("Movies/big.mp4", "0123456789")
        source.put("Movies/small.mp4", "01")
        val plan = BackupPlanner.plan(source.all(), index(), maxFileSize = 5)
        assertEquals(1, plan.tooLarge.size)
        val summary = engine.run(plan, index(), null)
        assertEquals(1, summary.copied)
        assertEquals(1, summary.skippedTooLarge)
        assertFalse(drive.exists("PhoneBackup/Phone/Videos/big.mp4"))
    }

    @Test
    fun logIsWrittenToTheDrive() {
        source.put("Documents/a.txt", "x")
        val idx = index()
        val log = RunLog(drive, "PhoneBackup/Phone/logs/run.txt", clock, ZoneOffset.UTC)
        engine.run(BackupPlanner.plan(source.all(), idx), idx, log)
        val text = drive.text("PhoneBackup/Phone/logs/run.txt")!!
        assertTrue("Copied: Documents/a.txt" in text)
        assertTrue("Finished: 1 copied" in text)
    }

    @Test
    fun failureToPrepareTheDriveIsLoggedBeforeItIsReported() {
        source.put("Documents/a.txt", "x")
        val logDrive = FakeDrive()
        val log = RunLog(logDrive, "run.txt", clock, ZoneOffset.UTC)
        drive.readOnly = true
        val idx = index()
        assertFailsWith<java.io.IOException> { engine.run(BackupPlanner.plan(source.all(), idx), idx, log) }
        val text = logDrive.text("run.txt")!!
        assertTrue("Backup started" in text)
        assertTrue("could not prepare the drive" in text)
    }

    @Test
    fun aFileThatCannotBeReadIsAProblemAndTheRunGoesOn() {
        source.put("Documents/a.txt", "a")
        source.put("Documents/b.txt", "b")
        val idx = index()
        val plan = BackupPlanner.plan(source.all(), idx)
        source.files.remove("Documents/a.txt") // deleted after the scan
        val summary = engine.run(plan, idx, null)
        assertEquals(RunOutcome.DONE, summary.outcome)
        assertEquals(listOf("Documents/a.txt"), summary.failed)
        assertEquals(1, summary.copied)
        assertEquals("b", drive.text("PhoneBackup/Phone/Documents/b.txt"))
    }

    @Test
    fun aFailedIndexWriteIsAProblemAndTheCopyIsAdoptedNextTime() {
        source.put("Documents/a.txt", "a")
        drive.failIndexAppend = true
        val first = runOnce()
        assertEquals(RunOutcome.DONE, first.outcome)
        assertEquals(listOf("Documents/a.txt"), first.failed)
        assertEquals("a", drive.text("PhoneBackup/Phone/Documents/a.txt"))

        drive.failIndexAppend = false
        val second = runOnce()
        assertTrue(second.failed.isEmpty())
        assertFalse(drive.exists("PhoneBackup/Phone/Documents/a (2).txt"))
        assertEquals("PhoneBackup/Phone/Documents/a.txt", index()["Documents/a.txt"]!!.backupPath)
    }

    @Test
    fun changedFileWhoseOldCopyWasNumberedGetsADatedCopyOfItsOwnName() {
        drive.files["PhoneBackup/Phone/Documents/a.txt"] = "someone else's".toByteArray()
        source.put("Documents/a.txt", "v1", modified = 1)
        runOnce()
        assertEquals("PhoneBackup/Phone/Documents/a (2).txt", index()["Documents/a.txt"]!!.backupPath)
        source.put("Documents/a.txt", "v2", modified = 2)
        runOnce()
        assertEquals("v2", drive.text("PhoneBackup/Phone/Documents/a (2025-12-02).txt"))
        assertEquals("v1", drive.text("PhoneBackup/Phone/Documents/a (2).txt"))
        assertEquals("someone else's", drive.text("PhoneBackup/Phone/Documents/a.txt"))
    }

    @Test
    fun progressReachesTheEnd() {
        (1..3).forEach { source.put("Documents/f$it.txt", "abc") }
        val idx = index()
        var last: Progress? = null
        engine.run(BackupPlanner.plan(source.all(), idx), idx, null) { last = it }
        assertEquals(3, last!!.filesDone)
        assertEquals(1f, last!!.fraction)
    }
}
