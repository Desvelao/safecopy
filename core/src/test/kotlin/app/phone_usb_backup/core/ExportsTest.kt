package app.phone_usb_backup.core

import app.phone_usb_backup.core.settings.RiskyChange
import app.phone_usb_backup.core.settings.Settings
import app.phone_usb_backup.core.settings.SettingsCodec
import app.phone_usb_backup.core.settings.SettingsGuard
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ExportsTest {
    private val clock = FakeClock() // 2025-12-02
    private val source = FakeSource()
    private val drive = FakeDrive()
    private val layout = DriveLayout("Phone")
    private val writer = ExportWriter(drive, layout, clock, ZoneOffset.UTC)

    private fun indexText() = drive.text(layout.indexPath)
    private fun index() = DriveIndex.parse(indexText())

    /** A backup run first, as in the app: it creates the index. */
    private fun backup() {
        val idx = index()
        BackupEngine(source, drive, layout, clock, ZoneOffset.UTC).run(BackupPlanner.plan(source.all(), idx), idx, null)
    }

    private fun write(text: String, kind: ExportKind = ExportKind.CONTACTS, verify: Boolean = true) =
        writer.write(kind, text.toByteArray(), index(), verify, null)

    @Test
    fun firstExportIsADatedFileWithAnIndexLine() {
        source.put("Documents/a.txt", "a")
        backup()
        val r = write("BEGIN:VCARD\r\nFN:Ana\r\nEND:VCARD\r\n")
        assertEquals(ExportOutcome.Written("PhoneBackup/Phone/Contacts/contacts (2025-12-02).vcf"), r)
        assertEquals("BEGIN:VCARD\r\nFN:Ana\r\nEND:VCARD\r\n", drive.text("PhoneBackup/Phone/Contacts/contacts (2025-12-02).vcf"))
        val e = index().getValue("/export/contacts")
        assertEquals("PhoneBackup/Phone/Contacts/contacts (2025-12-02).vcf", e.backupPath)
        assertTrue(Checksums.isChecksum(e.checksum))
        assertTrue(drive.files.keys.none { it.endsWith(".part") })
    }

    @Test
    fun unchangedIsNotWrittenAgainAndAChangeKeepsTheOldFile() {
        backup()
        write("v1")
        val files = drive.files.size
        assertEquals(ExportOutcome.Unchanged, write("v1"))
        assertEquals(files, drive.files.size)

        assertEquals(ExportOutcome.Written("PhoneBackup/Phone/Contacts/contacts (2025-12-02 2).vcf"), write("v2"))
        assertEquals("v1", drive.text("PhoneBackup/Phone/Contacts/contacts (2025-12-02).vcf"))
        clock.t += 86_400_000
        assertEquals(ExportOutcome.Written("PhoneBackup/Phone/Contacts/contacts (2025-12-03).vcf"), write("v3"))
        // Contacts and calendar are separate.
        assertEquals(ExportOutcome.Written("PhoneBackup/Phone/Calendar/calendar (2025-12-03).ics"), write("v3", ExportKind.CALENDAR))
    }

    @Test
    fun aCopyThatDoesNotMatchGetsNoIndexLine() {
        backup()
        drive.corrupt = { it.endsWith(".vcf.part") }
        assertIs<ExportOutcome.Failed>(write("v1"))
        assertEquals(null, index()["/export/contacts"])
        drive.corrupt = { false }
        assertEquals(ExportOutcome.Written("PhoneBackup/Phone/Contacts/contacts (2025-12-02 2).vcf"), write("v1"))
    }

    @Test
    fun aDamagedExportIsWrittenAgainAndChecksCoverExports() {
        backup()
        write("v1")
        drive.files["PhoneBackup/Phone/Contacts/contacts (2025-12-02).vcf"] = "x1".toByteArray()
        val c = BackupChecker(source, drive, layout, clock).check(indexText(), emptyMap(), null)
        assertEquals(listOf("PhoneBackup/Phone/Contacts/contacts (2025-12-02).vcf"), c.damaged)
        assertEquals(Checksums.DAMAGED, index().getValue("/export/contacts").checksum)
        assertIs<ExportOutcome.Written>(write("v1"))
        // The planner never treats an export as a phone file.
        assertTrue(BackupPlanner.plan(source.all(), index()).items.isEmpty())
    }

    @Test
    fun anExportIsRestoredToDownloadAndBrowsedByFolder() {
        backup()
        write("v1")
        write("v1", ExportKind.CALENDAR)
        val phone = FakePhone()
        val r = Restorer(drive, phone).restore(index().getValue("/export/contacts"))
        assertEquals(RestoreResult.Restored("Download/contacts (2025-12-02).vcf", false), r)
        val top = DriveBrowser(indexText(), layout).list("")
        assertEquals(listOf("Calendar", "Contacts"), top.folders.map { it.name })
        assertFalse(Exports.isExport("Documents/a.txt"))
    }

    @Test
    fun settingsForExports() {
        assertFalse(Settings().saveContacts)
        val on = Settings(saveContacts = true, saveCalendar = true)
        assertEquals(on, SettingsCodec.decode(SettingsCodec.encode(on)))
        assertTrue(SettingsGuard.riskyChanges(Settings(), on).isEmpty())
        assertEquals(setOf(RiskyChange.EXPORT_OFF), SettingsGuard.riskyChanges(on, on.copy(saveCalendar = false)))
    }

    // --- iCalendar ---

    private val madrid10 = java.time.ZonedDateTime.of(2026, 12, 2, 10, 0, 0, 0, java.time.ZoneId.of("Europe/Madrid")).toInstant().toEpochMilli()

    private fun ics(vararg e: CalEvent) = IcsWriter.write(e.toList(), "Test App")

    @Test
    fun icsHasTheFrameAndKeepsLocalTimeWithItsZone() {
        val text = ics(CalEvent("u1", title = "Doctor", startMillis = madrid10, endMillis = madrid10 + 3_600_000, timeZone = "Europe/Madrid"))
        val lines = text.split("\r\n")
        assertEquals("BEGIN:VCALENDAR", lines.first())
        assertEquals("", lines.last()) // every line ends with CRLF
        assertTrue("PRODID:-//Test App//EN" in lines)
        assertTrue("DTSTART;TZID=Europe/Madrid:20261202T100000" in lines)
        assertTrue("DTEND;TZID=Europe/Madrid:20261202T110000" in lines)
        assertTrue("DTSTAMP:20261202T090000Z" in lines)
        assertTrue("SUMMARY:Doctor" in lines)
        // Without a known zone: UTC.
        assertTrue("DTSTART:20261202T090000Z" in ics(CalEvent("u2", startMillis = madrid10, timeZone = "Nowhere/Zone")).split("\r\n"))
    }

    @Test
    fun icsAllDayRepeatingRemindersAndEscaping() {
        val day = 1_796_169_600_000L // 2026-12-02T00:00Z
        val text = ics(
            CalEvent(
                "u1", title = "Birthday; Ana, party", description = "Line 1\nLine 2 \\ end", startMillis = day,
                duration = "P1D", allDay = true, rrule = "FREQ=YEARLY", exdate = "20271202", reminderMinutes = listOf(15, -1, 15, 0),
            ),
        )
        val lines = text.split("\r\n")
        assertTrue("DTSTART;VALUE=DATE:20261202" in lines)
        assertTrue("DURATION:P1D" in lines)
        assertTrue("RRULE:FREQ=YEARLY" in lines)
        assertTrue("EXDATE;VALUE=DATE:20271202" in lines)
        assertTrue("SUMMARY:Birthday\\; Ana\\, party" in lines)
        assertTrue("DESCRIPTION:Line 1\\nLine 2 \\\\ end" in lines)
        assertEquals(listOf("TRIGGER:-PT0M", "TRIGGER:-PT15M"), lines.filter { it.startsWith("TRIGGER") })
        assertTrue("DURATION:PT3600S" in ics(CalEvent("u", startMillis = day, duration = "P3600S", rrule = "FREQ=DAILY")).split("\r\n"))
        assertTrue("EXDATE;TZID=Europe/Madrid:20261209T100000,20261216T100000" in
            ics(CalEvent("u", startMillis = day, exdate = "Europe/Madrid;20261209T100000,20261216T100000")).split("\r\n"))
    }

    @Test
    fun icsChangedAndCancelledInstancesOfASeries() {
        val week = 7 * 86_400_000L
        val series = CalEvent("s1", title = "Class", startMillis = madrid10, duration = "P3600S", timeZone = "Europe/Madrid", rrule = "FREQ=WEEKLY")
        val moved = CalEvent("x1", title = "Class (moved)", startMillis = madrid10 + week + 3_600_000, endMillis = madrid10 + week + 7_200_000,
            timeZone = "Europe/Madrid", originalUid = "s1", originalStartMillis = madrid10 + week)
        val gone = CalEvent("x2", startMillis = madrid10 + 2 * week, originalUid = "s1", originalStartMillis = madrid10 + 2 * week, cancelled = true)
        val text = ics(moved, gone, series)
        val events = text.split("BEGIN:VEVENT").drop(1)
        assertEquals(2, events.size)
        assertTrue(events[0].contains("RRULE:FREQ=WEEKLY")) // the series first
        assertTrue(events[0].contains("EXDATE;TZID=Europe/Madrid:20261216T100000"))
        assertTrue(events[1].contains("UID:s1"))
        assertTrue(events[1].contains("RECURRENCE-ID;TZID=Europe/Madrid:20261209T100000"))
        assertEquals(text, ics(series, gone, moved)) // order of the input does not matter
    }

    @Test
    fun longLinesAreFoldedWithoutSplittingACharacter() {
        val title = "Cumpleaños de la abuela María " + "ñ".repeat(60)
        val text = ics(CalEvent("u", title = title, startMillis = 0))
        for (line in text.split("\r\n")) assertTrue(line.toByteArray().size <= 75, line)
        val unfolded = text.replace("\r\n ", "")
        assertTrue(unfolded.contains("SUMMARY:$title"))
    }
}
