package app.phone_usb_backup.core

import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FreeUpTest {
    private val source = FakeSource()
    private val drive = FakeDrive()
    private val phone = FakePhone()
    private val layout = DriveLayout("Phone")

    /** Backs up everything in [source] and copies the same files into the fake phone (one storage in the app). */
    private fun backUp(): MutableMap<String, IndexEntry> {
        source.files.forEach { (path, v) -> phone.files[path] = v.second.copyOf() }
        val index = DriveIndex.parse(drive.text(layout.indexPath))
        BackupEngine(source, drive, layout, FakeClock(), ZoneOffset.UTC).run(BackupPlanner.plan(source.all(), index), index, null)
        return DriveIndex.parse(drive.text(layout.indexPath))
    }

    @Test
    fun onlyCheckedUnchangedFilesAreOffered() {
        source.put("DCIM/Camera/a.jpg", "aaaa")
        source.put("DCIM/Camera/b.jpg", "bb")
        source.put("Documents/c.txt", "c")
        val index = backUp()
        // b.jpg changed since its backup; c.txt has an old copy without a checksum; d.txt was never backed up.
        source.put("DCIM/Camera/b.jpg", "bb2", modified = 2_000)
        index["Documents/c.txt"] = index.getValue("Documents/c.txt").copy(checksum = null)
        source.put("Documents/d.txt", "d")
        val groups = FreeUp.candidates(source.all(), index)
        assertEquals(listOf("DCIM/Camera"), groups.map { it.folder })
        assertEquals(listOf("DCIM/Camera/a.jpg"), groups.single().files.map { it.file.path })
        assertEquals(4, groups.single().bytes)
        // A damaged copy is never offered.
        index["DCIM/Camera/a.jpg"] = index.getValue("DCIM/Camera/a.jpg").copy(checksum = Checksums.DAMAGED)
        assertTrue(FreeUp.candidates(source.all(), index).isEmpty())
    }

    @Test
    fun deletesOnlyWhatIsStillIdenticalOnBothSides() {
        source.put("DCIM/a.jpg", "aaaa")
        source.put("DCIM/b.jpg", "bbbb")
        source.put("DCIM/c.jpg", "cccc")
        source.put("DCIM/d.jpg", "dddd")
        val index = backUp()
        val files = FreeUp.candidates(source.all(), index).flatMap { it.files }
        assertEquals(4, files.size)
        // Since the list was made: b changed on the phone, c's copy on the drive got damaged, d's copy went missing.
        phone.files["DCIM/b.jpg"] = "bbbX".toByteArray()
        val cCopy = index.getValue("DCIM/c.jpg").backupPath
        drive.files[cCopy] = "cccX".toByteArray()
        drive.files.remove(index.getValue("DCIM/d.jpg").backupPath)
        val driveBefore = drive.files.mapValues { it.value.toList() }
        val deleted = ArrayList<String>()
        val result = FreeUpper(drive, phone).free(files, onDeleted = { deleted += it })
        assertEquals(1, result.deleted)
        assertEquals(4, result.freedBytes)
        assertEquals(listOf("DCIM/a.jpg"), deleted)
        assertEquals(listOf("DCIM/b.jpg", "DCIM/c.jpg", "DCIM/d.jpg"), result.kept)
        assertTrue("DCIM/a.jpg" !in phone.files && "DCIM/b.jpg" in phone.files && "DCIM/c.jpg" in phone.files)
        // The drive is never changed.
        assertEquals(driveBefore, drive.files.mapValues { it.value.toList() })
    }

    @Test
    fun aDriveThatGoesAwayStopsEverything() {
        source.put("DCIM/a.jpg", "aaaa")
        source.put("DCIM/b.jpg", "bbbb")
        val files = FreeUp.candidates(source.all(), backUp()).flatMap { it.files }
        drive.available = false
        val result = FreeUpper(drive, phone).free(files)
        assertTrue(result.driveLost)
        assertEquals(0, result.deleted)
        assertEquals(2, phone.files.size)
    }
}
