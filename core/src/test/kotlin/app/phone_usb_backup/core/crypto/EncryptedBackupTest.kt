package app.phone_usb_backup.core.crypto

import app.phone_usb_backup.core.BackupChecker
import app.phone_usb_backup.core.BackupEngine
import app.phone_usb_backup.core.BackupPlanner
import app.phone_usb_backup.core.DriveBrowser
import app.phone_usb_backup.core.DriveIndex
import app.phone_usb_backup.core.DriveLayout
import app.phone_usb_backup.core.ExportKind
import app.phone_usb_backup.core.ExportOutcome
import app.phone_usb_backup.core.ExportWriter
import app.phone_usb_backup.core.FakeClock
import app.phone_usb_backup.core.FakeDrive
import app.phone_usb_backup.core.FakePhone
import app.phone_usb_backup.core.FakeSource
import app.phone_usb_backup.core.FreeUp
import app.phone_usb_backup.core.FreeUpper
import app.phone_usb_backup.core.RestoreResult
import app.phone_usb_backup.core.Restorer
import app.phone_usb_backup.core.RunOutcome
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EncryptedBackupTest {
    private val source = FakeSource()
    private val drive = FakeDrive()
    private val layout = DriveLayout("Phone", encrypted = true)
    private val id = AgeIdentity.generate(SeqRandom(11))
    private val codec = AgeCodec(id.recipient, SeqRandom(12))
    private val reader = DriveReader(drive, id)
    private val clock = FakeClock()

    private fun index() = DriveIndex.parse(drive.text(layout.indexPath))
    private fun engine() = BackupEngine(source, drive, layout, clock, ZoneOffset.UTC, codec, reader)

    private fun backUp() = index().let { idx -> engine().run(BackupPlanner.plan(source.all(), idx), idx, null) }

    @Test
    fun copiesAreEncryptedAndStillChecked() {
        source.put("DCIM/Camera/IMG_1.jpg", "photo bytes")
        source.put("Documents/letter.txt", "dear helper")
        val s = backUp()
        assertEquals(RunOutcome.DONE, s.outcome)
        assertEquals(2, s.verified)
        val photo = "PhoneBackup/Phone (encrypted)/Photos/1970/01/IMG_1.jpg.age"
        assertTrue(drive.files.containsKey(photo), drive.files.keys.toString())
        // The drive holds age files, not the photo; the reader gets the photo back; the index has the phone's checksum.
        assertTrue(drive.text(photo)!!.startsWith("age-encryption.org/v1\n-> X25519 "))
        assertFalse(drive.text(photo)!!.contains("photo bytes"))
        assertEquals("photo bytes", reader.open(photo)!!.readBytes().decodeToString())
        assertEquals(app.phone_usb_backup.core.Checksums.sha256("photo bytes".byteInputStream()), index()["DCIM/Camera/IMG_1.jpg"]!!.checksum)
        // Without the key nothing opens.
        assertFailsWith<KeyNeededException> { DriveReader(drive).open(photo) }
        // Nothing new the second time; a changed file gets a dated copy, still ending in .age.
        assertEquals(0, backUp().copied)
        source.put("Documents/letter.txt", "dear helper, again", modified = 2_000)
        backUp()
        assertTrue(drive.files.containsKey("PhoneBackup/Phone (encrypted)/Documents/letter (2025-12-02).txt.age"), drive.files.keys.toString())
    }

    @Test
    fun aCopyMadeBeforeAnInterruptionIsAdoptedNotCopiedAgain() {
        source.put("Documents/a.txt", "aaa")
        backUp()
        // The index line was lost (the run was killed right after the rename): the next run finds the copy and keeps it.
        val idx = drive.text(layout.indexPath)!!
        drive.files[layout.indexPath] = idx.lines().filter { !it.startsWith("Documents/a.txt") }.joinToString("\n").toByteArray()
        val s = backUp()
        assertEquals(1, s.copied)
        assertEquals(1, drive.files.keys.count { it.endsWith("a.txt.age") })
    }

    @Test
    fun checkRestoreExportAndFreeUpReadThroughTheKey() {
        source.put("Documents/a.txt", "aaa")
        backUp()
        val checker = BackupChecker(source, drive, layout, clock, reader)
        val summary = checker.check(drive.text(layout.indexPath), source.all().associateBy { it.path }, null)
        assertEquals(1, summary.safe)
        // Restore puts the plain file back on the phone.
        val phone = FakePhone()
        val r = Restorer(drive, phone, reader).restore(index().getValue("Documents/a.txt"))
        assertTrue(r is RestoreResult.Restored)
        assertEquals("aaa", phone.text("Documents/a.txt"))
        // Contacts are encrypted too, and the browse list shows plain names.
        val idx = index()
        val out = ExportWriter(drive, layout, clock, ZoneOffset.UTC, codec, reader).write(ExportKind.CONTACTS, "BEGIN:VCARD".toByteArray(), idx, true, null)
        assertTrue(out is ExportOutcome.Written && out.path.endsWith("contacts (2025-12-02).vcf.age"))
        val names = DriveBrowser(drive.text(layout.indexPath), layout).list("Documents").files.map { it.name }
        assertEquals(listOf("a.txt"), names)
        // Free up space compares the decrypted copy.
        phone.files["Documents/a.txt"] = "aaa".toByteArray()
        val files = FreeUp.candidates(source.all(), index()).flatMap { it.files }
        assertEquals(1, FreeUpper(drive, phone, reader::open).free(files).deleted)
    }

    @Test
    fun copiesMadeWithAnEarlierKeyStillOpenAfterANewKey() {
        source.put("Documents/a.txt", "old key")
        backUp()
        val path = index().getValue("Documents/a.txt").backupPath
        val newKey = AgeIdentity.generate(SeqRandom(99))
        assertFailsWith<AgeException> { DriveReader(drive, newKey).open(path)!!.readBytes() }
        assertEquals("old key", DriveReader(drive, newKey, listOf(id)).open(path)!!.readBytes().decodeToString())
    }
}
