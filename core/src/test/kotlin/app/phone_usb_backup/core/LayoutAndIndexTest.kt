package app.phone_usb_backup.core

import app.phone_usb_backup.core.fs.SourceFile
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LayoutAndIndexTest {
    private val layout = DriveLayout("Ana's Pixel")
    private val dec2026 = LocalDate.of(2026, 12, 2).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()

    private fun target(path: String) = layout.targetFor(SourceFile(path, 1, dec2026), ZoneOffset.UTC)

    @Test
    fun photosGoByYearAndMonth() {
        assertEquals("PhoneBackup/Ana's Pixel/Photos/2026/12/IMG_1.jpg", target("DCIM/Camera/IMG_1.jpg"))
        assertEquals("PhoneBackup/Ana's Pixel/Photos/2026/12/s.png", target("Pictures/Screenshots/s.png"))
    }

    @Test
    fun photosKeepTheirPhoneFoldersWhenSortingIsOff() {
        val plain = DriveLayout("Ana's Pixel", sortPhotos = false)
        fun at(path: String) = plain.targetFor(SourceFile(path, 1, dec2026), ZoneOffset.UTC)
        assertEquals("PhoneBackup/Ana's Pixel/DCIM/Camera/IMG_1.jpg", at("DCIM/Camera/IMG_1.jpg"))
        assertEquals("PhoneBackup/Ana's Pixel/Pictures/Screenshots/s.png", at("Pictures/Screenshots/s.png"))
        assertEquals("PhoneBackup/Ana's Pixel/Videos/a.mp4", at("Movies/a.mp4"))
        assertEquals("PhoneBackup/Ana's Pixel/Other/MyPics/a.jpg", at("MyPics/a.jpg"))
    }

    @Test
    fun driveFolderNamesMatchWhereFilesGo() {
        assertEquals(DriveLayout.PHOTOS_BY_DATE, layout.driveFolderFor("DCIM"))
        assertEquals("Videos", layout.driveFolderFor("Movies"))
        assertEquals("Downloads", layout.driveFolderFor("Download"))
        assertEquals("Music", layout.driveFolderFor("Music"))
        assertEquals("WhatsApp", layout.driveFolderFor("Android/media/com.whatsapp/WhatsApp/Media"))
        assertEquals("WhatsApp Business", layout.driveFolderFor("WhatsApp Business/Media"))
        assertEquals("Other/Notes/Family", layout.driveFolderFor("Notes/Family"))
        assertEquals("DCIM", DriveLayout("P", sortPhotos = false).driveFolderFor("DCIM"))
        for (f in listOf("Movies", "Download", "Documents", "Notes/Family")) {
            assertTrue(target("$f/a.txt").startsWith("PhoneBackup/Ana's Pixel/" + layout.driveFolderFor(f) + "/"))
        }
    }

    @Test
    fun drivePathsUseAsciiDigitsWhateverThePhoneLanguage() {
        val saved = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale.forLanguageTag("ar-EG-u-nu-arab"))
            assertEquals("PhoneBackup/Ana's Pixel/Photos/2026/12/IMG_1.jpg", target("DCIM/Camera/IMG_1.jpg"))
            assertEquals("1.5 MB", RunLog.formatBytes(3L shl 19))
        } finally {
            java.util.Locale.setDefault(saved)
        }
    }

    @Test
    fun otherFoldersKeepTheirShape() {
        assertEquals("PhoneBackup/Ana's Pixel/Videos/a.mp4", target("Movies/a.mp4"))
        assertEquals("PhoneBackup/Ana's Pixel/Downloads/x/b.pdf", target("Download/x/b.pdf"))
        assertEquals("PhoneBackup/Ana's Pixel/Documents/c.txt", target("Documents/c.txt"))
        assertEquals("PhoneBackup/Ana's Pixel/WhatsApp/WhatsApp Images/w.jpg", target("Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/w.jpg"))
        assertEquals("PhoneBackup/Ana's Pixel/WhatsApp/Voice/v.opus", target("WhatsApp/Media/Voice/v.opus"))
        assertEquals(
            "PhoneBackup/Ana's Pixel/WhatsApp Business/WhatsApp Business Images/w.jpg",
            target("Android/media/com.whatsapp.w4b/WhatsApp Business/Media/WhatsApp Business Images/w.jpg"),
        )
        assertEquals("PhoneBackup/Ana's Pixel/WhatsApp Business/Voice/v.opus", target("WhatsApp Business/Media/Voice/v.opus"))
        assertEquals("PhoneBackup/Ana's Pixel/Other/Notes/n.txt", target("Notes/n.txt"))
    }

    @Test
    fun pickedFolderIsTheBase() {
        assertEquals("PhoneBackup", DriveLayout.baseFor(""))
        assertEquals("", DriveLayout.baseFor("PhoneBackup"))
        val inFolder = DriveLayout("Pixel", DriveLayout.baseFor("PhoneBackup"))
        assertEquals("Pixel", inFolder.root)
        assertEquals(".phone-backup-id", inFolder.markerPath)
        assertEquals("Pixel/index", inFolder.indexPath)
        assertEquals("PhoneBackup/.phone-backup-id", DriveLayout("Pixel").markerPath)
    }

    @Test
    fun namesAreMadeSafeForFat() {
        assertEquals("a_b_c", DriveLayout.safeName("a:b?c"))
        assertEquals("con_.txt", DriveLayout.safeName("con.txt"))
        assertEquals("NUL_", DriveLayout.safeName("NUL"))
        assertEquals("Com1_.tar.gz", DriveLayout.safeName("Com1.tar.gz"))
        assertEquals("console.txt", DriveLayout.safeName("console.txt"))
        assertEquals("COM10.log", DriveLayout.safeName("COM10.log"))
        assertEquals("PhoneBackup/Phone", DriveLayout("").root)
        assertEquals("PhoneBackup/x_y", DriveLayout("x/y").root)
    }

    @Test
    fun datedAndNumberedNames() {
        val d = LocalDate.of(2026, 12, 2)
        assertEquals("A/photo (2026-12-02).jpg", DriveLayout.datedName("A/photo.jpg", d))
        assertEquals("A/photo (2026-12-02 2).jpg", DriveLayout.datedName("A/photo.jpg", d, 2))
        assertEquals("README (2026-12-02)", DriveLayout.datedName("README", d))
        assertEquals("A/photo (3).jpg", DriveLayout.numberedName("A/photo.jpg", 3))
    }

    @Test
    fun longNamesAreShortenedButKeepTheirExtension() {
        val long = "x".repeat(300) + ".jpg"
        val safe = DriveLayout.safeName(long)
        assertEquals(DriveLayout.MAX_NAME, safe.length)
        assertTrue(safe.endsWith("x.jpg"))
        val dated = DriveLayout.datedName("A/$safe", LocalDate.of(2026, 12, 2), 12).substringAfterLast('/')
        assertTrue(dated.length <= DriveLayout.MAX_NAME)
        assertTrue(dated.endsWith("x (2026-12-02 12).jpg"))
        assertTrue(DriveLayout.numberedName(safe, 2).length <= DriveLayout.MAX_NAME)
        val emoji = DriveLayout.safeName("a" + "\uD83D\uDE00".repeat(200))
        assertTrue(!Character.isHighSurrogate(emoji.last()))
    }

    @Test
    fun indexSkipsCutOffLinesAndReadsWindowsLineEnds() {
        val text = DriveIndex.HEADER + "\r\n" +
            DriveIndex.encode(IndexEntry("a.txt", "PB/a.txt", 1, 2)).replace("\n", "\r\n") +
            "b.txt\tPB/b.txt\t1"
        val idx = DriveIndex.parse(text)
        assertEquals(setOf("a.txt"), idx.keys)
        assertEquals(IndexEntry("a.txt", "PB/a.txt", 1, 2), idx["a.txt"])
    }

    @Test
    fun indexRoundTripsAndLastLineWins() {
        val a = IndexEntry("DCIM/a\tb.jpg", "PB/x\\y.jpg", 10, 20)
        val b = IndexEntry("Docs/n\nl.txt", "PB/n.txt", 1, 2, "abc")
        val newer = a.copy(backupPath = "PB/x (2).jpg", size = 11)
        val text = DriveIndex.HEADER + "\n" + DriveIndex.encode(a) + DriveIndex.encode(b) + "garbage line\n" + DriveIndex.encode(newer)
        val parsed = DriveIndex.parse(text)
        assertEquals(2, parsed.size)
        assertEquals(newer, parsed[a.phonePath])
        assertEquals(b, parsed[b.phonePath])
        assertTrue(DriveIndex.parse(null).isEmpty())
    }

    @Test
    fun phonePathStartingWithHashIsNotReadAsAComment() {
        val e = IndexEntry("#Archive/a.pdf", "PhoneBackup/Phone/#Archive/a.pdf", 3, 4)
        val line = DriveIndex.encode(e)
        assertTrue(!line.startsWith("#"))
        assertEquals(e, DriveIndex.parse(DriveIndex.HEADER + "\n" + line)["#Archive/a.pdf"])
    }

    @Test
    fun excludeRulesMatchNamesAnywhereInThePath() {
        val r = ExcludeRules(ExcludeRules.DEFAULTS)
        assertTrue(r.excludesPath("DCIM/.thumbnails/1.jpg"))
        assertTrue(r.excludesPath("Download/x.TMP"))
        assertTrue(r.excludesPath("Android/media/app/cache/a"))
        assertTrue(r.excludesPath("DCIM/.trashed-123-IMG.jpg"))
        assertEquals(false, r.excludesPath("DCIM/Camera/IMG.jpg"))
        assertEquals(false, r.excludesPath("Documents/cache notes.txt"))
    }

    @Test
    fun anUnreadableMarkerIsKeptAsideAndReplacedByANewOne() {
        val drive = FakeDrive()
        val path = "PhoneBackup/.phone-backup-id"
        drive.files[path] = "phone-usb".toByteArray() // cut short
        val m = DriveMarker.readOrCreate(drive, path) { DriveMarker("new1", "Pixel", "2026-12-02") }
        assertEquals("new1", m.id)
        assertEquals(m, DriveMarker.parse(drive.text(path)))
        assertEquals("phone-usb", drive.text("PhoneBackup/.phone-backup-id (unreadable)"))
        // A readable marker is used as it is.
        assertEquals(m, DriveMarker.readOrCreate(drive, path) { error("must not make a new one") })
    }

    @Test
    fun markerRoundTrips() {
        val m = DriveMarker("abc123", "Pixel", "2026-12-02")
        assertEquals(m, DriveMarker.parse(m.encode()))
        assertNull(DriveMarker.parse("something else"))
        assertEquals(32, DriveMarker.newId { ByteArray(it) { 1 } }.length)
    }

    @Test
    fun driveIdentity() {
        val m = DriveMarker("id1", "", "")
        assertEquals(DriveCheck.MISSING, DriveIdentity.check(false, m, "id1"))
        assertEquals(DriveCheck.OK, DriveIdentity.check(true, m, "id1"))
        assertEquals(DriveCheck.NOT_YOURS, DriveIdentity.check(true, m, "id2"))
        assertEquals(DriveCheck.NOT_YOURS, DriveIdentity.check(true, null, "id1"))
        assertEquals(DriveCheck.NEW_DRIVE, DriveIdentity.check(true, null, null))
    }
}
