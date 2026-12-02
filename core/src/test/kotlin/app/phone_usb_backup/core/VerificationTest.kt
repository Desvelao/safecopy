package app.phone_usb_backup.core

import app.phone_usb_backup.core.settings.RiskyChange
import app.phone_usb_backup.core.settings.Settings
import app.phone_usb_backup.core.settings.SettingsCodec
import app.phone_usb_backup.core.settings.SettingsGuard
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VerificationTest {
    private val clock = FakeClock()
    private val source = FakeSource()
    private val drive = FakeDrive()
    private val layout = DriveLayout("Phone")
    private val engine = BackupEngine(source, drive, layout, clock, ZoneOffset.UTC)
    private val checker = BackupChecker(source, drive, layout, clock)

    private fun indexText() = drive.text(layout.indexPath)
    private fun index() = DriveIndex.parse(indexText())

    private fun backup(verify: Boolean = true): RunSummary {
        val idx = index()
        return engine.run(BackupPlanner.plan(source.all(), idx), idx, null, verify = verify)
    }

    private fun check(cancelAfter: Int = -1): CheckSummary {
        var n = 0
        return checker.check(indexText(), source.all().associateBy { it.path }, null, isCancelled = { cancelAfter >= 0 && n++ >= cancelAfter })
    }

    private fun sha(text: String) = Checksums.sha256(text.byteInputStream())

    @Test
    fun sha256KnownValue() {
        assertEquals("sha256:ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", sha("abc"))
        assertTrue(Checksums.isChecksum(sha("")))
        assertFalse(Checksums.isChecksum(Checksums.DAMAGED))
        assertFalse(Checksums.isChecksum(null))
    }

    @Test
    fun copiesAreReadBackAndTheirChecksumStored() {
        source.put("Documents/a.txt", "hello")
        source.put("Documents/b.txt", "world")
        val s = backup()
        assertEquals(2, s.copied)
        assertEquals(2, s.verified)
        assertEquals(sha("hello"), index()["Documents/a.txt"]!!.checksum)
    }

    @Test
    fun withCheckingOffTheChecksumIsStillStored() {
        source.put("Documents/a.txt", "hello")
        val s = backup(verify = false)
        assertEquals(1, s.copied)
        assertEquals(0, s.verified)
        assertEquals(sha("hello"), index()["Documents/a.txt"]!!.checksum)
    }

    @Test
    fun aCopyThatDoesNotMatchGetsNoIndexLineAndIsCopiedAgainUnderANewName() {
        source.put("Documents/a.txt", "hello")
        drive.corrupt = { it.endsWith("a.txt.part") }
        val first = backup()
        assertEquals(0, first.copied)
        assertEquals(listOf("Documents/a.txt"), first.failed)
        assertNull(index()["Documents/a.txt"])
        val bad = drive.files.getValue("PhoneBackup/Phone/Documents/a.txt").copyOf()

        drive.corrupt = { false }
        val second = backup()
        assertEquals(1, second.verified)
        assertEquals("PhoneBackup/Phone/Documents/a (2).txt", index()["Documents/a.txt"]!!.backupPath)
        assertEquals("hello", drive.text("PhoneBackup/Phone/Documents/a (2).txt"))
        // The bad copy is never overwritten or removed.
        assertTrue(bad.contentEquals(drive.files.getValue("PhoneBackup/Phone/Documents/a.txt")))
    }

    @Test
    fun anAdoptedCopyGetsAChecksum() {
        source.put("Documents/a.txt", "hello")
        drive.files["PhoneBackup/Phone/Documents/a.txt"] = "hello".toByteArray()
        val s = backup()
        assertEquals(1, s.copied)
        assertEquals(1, s.verified)
        assertEquals(sha("hello"), index()["Documents/a.txt"]!!.checksum)
    }

    @Test
    fun checkFindsEverythingSafe() {
        source.put("Documents/a.txt", "hello")
        source.put("Documents/b.txt", "world")
        backup()
        val before = indexText()
        val c = check()
        assertEquals(CheckSummary(RunOutcome.DONE, 2, 2, emptyList(), emptyList()), c)
        assertTrue(c.allSafe)
        assertEquals(before, indexText())
    }

    @Test
    fun checkFindsADamagedCopyAndTheNextBackupCopiesItAgain() {
        source.put("Documents/a.txt", "hello")
        backup()
        drive.files["PhoneBackup/Phone/Documents/a.txt"] = "jello".toByteArray()
        val c = check()
        assertEquals(listOf("PhoneBackup/Phone/Documents/a.txt"), c.damaged)
        assertFalse(c.allSafe)
        assertEquals(Checksums.DAMAGED, index()["Documents/a.txt"]!!.checksum)

        // Checking again reports it again without another index line.
        val lines = indexText()!!.lines().size
        assertEquals(1, check().damaged.size)
        assertEquals(lines, indexText()!!.lines().size)

        val plan = BackupPlanner.plan(source.all(), index())
        assertEquals(ChangeKind.CHANGED, plan.items.single().kind)
        backup()
        assertEquals("PhoneBackup/Phone/Documents/a (2025-12-02).txt", index()["Documents/a.txt"]!!.backupPath)
        assertEquals("jello", drive.text("PhoneBackup/Phone/Documents/a.txt"))
        // The damaged old copy is still listed (and still damaged); the new one is safe.
        val after = check()
        assertEquals(1, after.safe)
        assertEquals(listOf("PhoneBackup/Phone/Documents/a.txt"), after.damaged)
    }

    @Test
    fun aMissingCopyCannotBeRead() {
        source.put("Documents/a.txt", "hello")
        backup()
        drive.files.remove("PhoneBackup/Phone/Documents/a.txt")
        val c = check()
        assertEquals(listOf("PhoneBackup/Phone/Documents/a.txt"), c.unreadable)
        assertEquals(0, c.safe)
    }

    @Test
    fun olderCopiesWithoutAChecksumGetOneWhenTheyMatchThePhone() {
        source.put("Documents/a.txt", "hello")
        drive.files[layout.indexPath] = (
            DriveIndex.HEADER + "\n" + DriveIndex.encode(IndexEntry("Documents/a.txt", "PhoneBackup/Phone/Documents/a.txt", 5, 1_000))
            ).toByteArray()
        drive.files["PhoneBackup/Phone/Documents/a.txt"] = "hello".toByteArray()
        assertEquals(1, check().safe)
        assertEquals(sha("hello"), index()["Documents/a.txt"]!!.checksum)
    }

    @Test
    fun anOlderCopyThatDiffersFromTheUnchangedPhoneFileIsDamaged() {
        source.put("Documents/a.txt", "hello")
        drive.files[layout.indexPath] = (
            DriveIndex.HEADER + "\n" + DriveIndex.encode(IndexEntry("Documents/a.txt", "PhoneBackup/Phone/Documents/a.txt", 5, 1_000))
            ).toByteArray()
        drive.files["PhoneBackup/Phone/Documents/a.txt"] = "jello".toByteArray()
        assertEquals(1, check().damaged.size)
        assertEquals(Checksums.DAMAGED, index()["Documents/a.txt"]!!.checksum)
    }

    @Test
    fun onlyTheLatestVersionIsBackfilledSoTheIndexStillPointsAtIt() {
        source.put("Documents/a.txt", "version 2", modified = 2)
        val old = IndexEntry("Documents/a.txt", "PhoneBackup/Phone/Documents/a.txt", 2, 1)
        val new = IndexEntry("Documents/a.txt", "PhoneBackup/Phone/Documents/a (2025-12-02).txt", 9, 2)
        drive.files[layout.indexPath] = (DriveIndex.HEADER + "\n" + DriveIndex.encode(old) + DriveIndex.encode(new)).toByteArray()
        drive.files[old.backupPath] = "v1".toByteArray()
        drive.files[new.backupPath] = "version 2".toByteArray()
        val c = check()
        assertEquals(2, c.checked)
        assertEquals(2, c.safe)
        val lines = indexText()!!.lines().filter { it.isNotBlank() && !it.startsWith("#") }
        assertEquals(3, lines.size)
        assertEquals(new.copy(checksum = sha("version 2")), index()["Documents/a.txt"])
    }

    @Test
    fun checkAfterATornIndexLineEndsItFirst() {
        source.put("Documents/a.txt", "hello")
        drive.files[layout.indexPath] = (
            DriveIndex.HEADER + "\n" + DriveIndex.encode(IndexEntry("Documents/a.txt", "PhoneBackup/Phone/Documents/a.txt", 5, 1_000)) + "Docu"
            ).toByteArray()
        drive.files["PhoneBackup/Phone/Documents/a.txt"] = "hello".toByteArray()
        check()
        assertEquals(sha("hello"), index()["Documents/a.txt"]!!.checksum)
    }

    @Test
    fun checkCanBeStoppedAndNoticesALostDrive() {
        source.put("Documents/a.txt", "hello")
        source.put("Documents/b.txt", "world")
        backup()
        assertEquals(RunOutcome.CANCELLED, check(cancelAfter = 0).outcome)
        drive.available = false
        val lost = check()
        assertEquals(RunOutcome.DRIVE_LOST, lost.outcome)
        assertFalse(lost.allSafe)
    }

    @Test
    fun parseAllKeepsOldVersions() {
        val a = IndexEntry("x", "B/x", 1, 1)
        val b = IndexEntry("x", "B/x (2).txt", 2, 2)
        val text = DriveIndex.HEADER + "\n" + DriveIndex.encode(a) + DriveIndex.encode(b) + DriveIndex.encode(b.copy(checksum = "sha256:00"))
        assertEquals(listOf(a, b.copy(checksum = "sha256:00")), DriveIndex.parseAll(text))
        assertEquals(b.copy(checksum = "sha256:00"), DriveIndex.parse(text)["x"])
    }

    @Test
    fun checkingSettingIsOnByDefaultAndTurningItOffIsRisky() {
        assertTrue(Settings().verifyCopies)
        val off = Settings(verifyCopies = false)
        assertEquals(off, SettingsCodec.decode(SettingsCodec.encode(off)))
        assertEquals(setOf(RiskyChange.VERIFY_OFF), SettingsGuard.riskyChanges(Settings(), off))
        assertTrue(SettingsGuard.riskyChanges(off, Settings()).isEmpty())
    }
}
