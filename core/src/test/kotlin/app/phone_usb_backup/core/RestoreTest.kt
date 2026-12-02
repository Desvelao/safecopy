package app.phone_usb_backup.core

import app.phone_usb_backup.core.fs.PhoneFs
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FakePhone : PhoneFs {
    val files = LinkedHashMap<String, ByteArray>()
    val modified = HashMap<String, Long>()
    var failWrites = false

    fun text(path: String) = files[path]?.toString(Charsets.UTF_8)

    override fun size(path: String): Long? = files[path]?.size?.toLong()
    override fun open(path: String): InputStream = ByteArrayInputStream(files[path] ?: throw IOException("missing $path"))
    override fun openWrite(path: String): OutputStream = object : ByteArrayOutputStream() {
        override fun write(b: ByteArray, off: Int, len: Int) {
            if (failWrites) throw IOException("phone full")
            super.write(b, off, len)
        }

        override fun close() {
            files[path] = toByteArray()
        }
    }.also { files[path] = ByteArray(0) }

    override fun rename(from: String, to: String) {
        if (files.containsKey(to)) throw IOException("exists: $to")
        files[to] = files.remove(from) ?: throw IOException("missing $from")
    }

    override fun delete(path: String): Boolean = files.remove(path) != null

    override fun setModified(path: String, millis: Long) {
        modified[path] = millis
    }
}

class RestoreTest {
    private val clock = FakeClock()
    private val source = FakeSource()
    private val drive = FakeDrive()
    private val layout = DriveLayout("Phone")
    private val phone = FakePhone()
    private val restorer = Restorer(drive, phone)

    private fun backup() {
        val idx = DriveIndex.parse(drive.text(layout.indexPath))
        BackupEngine(source, drive, layout, clock, ZoneOffset.UTC).run(BackupPlanner.plan(source.all(), idx), idx, null)
    }

    private fun entry(phonePath: String) = DriveIndex.parse(drive.text(layout.indexPath)).getValue(phonePath)

    @Test
    fun putsAFileBackWhereItWasWithItsDate() {
        source.put("DCIM/Camera/IMG_1.jpg", "photo", modified = 1_764_633_600_000L)
        backup()
        val r = restorer.restore(entry("DCIM/Camera/IMG_1.jpg"))
        assertEquals(RestoreResult.Restored("DCIM/Camera/IMG_1.jpg", renamed = false), r)
        assertEquals("photo", phone.text("DCIM/Camera/IMG_1.jpg"))
        assertEquals(1_764_633_600_000L, phone.modified["DCIM/Camera/IMG_1.jpg"])
        assertTrue(phone.files.keys.none { it.endsWith(".part") })
    }

    @Test
    fun theSameFileAlreadyOnThePhoneIsNotCopiedAgain() {
        source.put("Documents/a.txt", "hello")
        backup()
        phone.files["Documents/a.txt"] = "hello".toByteArray()
        assertEquals(RestoreResult.AlreadyOnPhone("Documents/a.txt"), restorer.restore(entry("Documents/a.txt")))
    }

    @Test
    fun aDifferentFileOnThePhoneIsNeverOverwritten() {
        source.put("Documents/a.txt", "hello")
        backup()
        phone.files["Documents/a.txt"] = "other".toByteArray()
        phone.files["Documents/a (restored).txt"] = "taken".toByteArray()
        val r = restorer.restore(entry("Documents/a.txt"))
        assertEquals(RestoreResult.Restored("Documents/a (restored 2).txt", renamed = true), r)
        assertEquals("other", phone.text("Documents/a.txt"))
        assertEquals("taken", phone.text("Documents/a (restored).txt"))
        assertEquals("hello", phone.text("Documents/a (restored 2).txt"))
    }

    @Test
    fun aDamagedCopyIsNotPutOnThePhone() {
        source.put("Documents/a.txt", "hello")
        backup()
        drive.files["PhoneBackup/Phone/Documents/a.txt"] = "jello".toByteArray()
        assertEquals(RestoreResult.Damaged, restorer.restore(entry("Documents/a.txt")))
        assertTrue(phone.files.isEmpty())
        assertEquals(RestoreResult.Damaged, restorer.restore(entry("Documents/a.txt").copy(checksum = Checksums.DAMAGED)))
    }

    @Test
    fun aMissingCopyAndAFailedWriteLeaveNothingBehind() {
        source.put("Documents/a.txt", "hello")
        backup()
        val e = entry("Documents/a.txt")
        phone.failWrites = true
        assertFailsWith<IOException> { restorer.restore(e) }
        assertTrue(phone.files.isEmpty())
        drive.files.remove(e.backupPath)
        assertEquals(RestoreResult.Missing, restorer.restore(e))
    }

    @Test
    fun anOldCopyWithoutChecksumIsRestored() {
        drive.files["PhoneBackup/Phone/Documents/a.txt"] = "hello".toByteArray()
        val e = IndexEntry("Documents/a.txt", "PhoneBackup/Phone/Documents/a.txt", 5, 7)
        assertEquals(RestoreResult.Restored("Documents/a.txt", false), restorer.restore(e))
    }

    @Test
    fun browseListsFoldersNewestYearFirstAndFiles() {
        source.put("DCIM/Camera/a.jpg", "a", modified = 1_764_633_600_000L) // 2025-12
        source.put("DCIM/Camera/b.jpg", "bb", modified = 1_733_011_200_000L) // 2024-12
        source.put("Documents/x.txt", "x1", modified = 1)
        backup()
        source.put("Documents/x.txt", "x2!", modified = 2)
        backup()
        val browser = DriveBrowser(drive.text(layout.indexPath), layout)
        assertEquals(4, browser.totalFiles)
        val top = browser.list("")
        assertEquals(listOf("Documents", "Photos"), top.folders.map { it.name })
        assertEquals(listOf(2, 2), top.folders.map { it.files })
        assertTrue(top.files.isEmpty())
        assertEquals(listOf("2025", "2024"), browser.list("Photos").folders.map { it.name })
        assertEquals(listOf("a.jpg"), browser.list("Photos/2025/12").files.map { it.name })
        val docs = browser.list("Documents").files
        assertEquals(listOf("x (2025-12-02).txt", "x.txt"), docs.map { it.name })
        assertEquals(listOf(false, true), docs.map { it.olderVersion })
        assertFalse(docs.any { it.damaged })
        assertTrue(DriveBrowser.isImage("A.JPG"))
        assertTrue(DriveBrowser.isVideo("v.mp4"))
    }
}
