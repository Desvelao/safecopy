package app.phone_usb_backup.core

import app.phone_usb_backup.core.fs.SourceFile
import app.phone_usb_backup.core.settings.FolderCategory
import app.phone_usb_backup.core.settings.HelperLock
import app.phone_usb_backup.core.settings.PinHasher
import app.phone_usb_backup.core.settings.RiskyChange
import app.phone_usb_backup.core.settings.Settings
import app.phone_usb_backup.core.settings.SettingsCodec
import app.phone_usb_backup.core.settings.SettingsGuard
import app.phone_usb_backup.core.settings.ThemeMode
import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RulesTest {
    private val today = LocalDate.of(2026, 12, 6) // a Sunday

    @Test
    fun freshnessColours() {
        assertEquals(Light.GREEN, Freshness.light(today.minusDays(3), today, 7))
        assertEquals(Light.AMBER, Freshness.light(today.minusDays(10), today, 7))
        assertEquals(Light.RED, Freshness.light(today.minusDays(20), today, 7))
        assertEquals(Light.RED, Freshness.light(null, today, 7))
    }

    @Test
    fun reminderOnTheChosenDayWhenDue() {
        assertTrue(ReminderRule.shouldRemind(today, today.minusDays(6), null, DayOfWeek.SUNDAY, 1))
        assertFalse(ReminderRule.shouldRemind(today, today.minusDays(1), null, DayOfWeek.SUNDAY, 1))
        assertFalse(ReminderRule.shouldRemind(today, today.minusDays(6), today, DayOfWeek.SUNDAY, 1))
        assertFalse(ReminderRule.shouldRemind(today.plusDays(1), today.minusDays(6), null, DayOfWeek.SUNDAY, 1))
        // Well overdue: remind on other days too, every three days.
        assertTrue(ReminderRule.shouldRemind(today.plusDays(1), today.minusDays(20), today.minusDays(5), DayOfWeek.SUNDAY, 1))
        assertFalse(ReminderRule.shouldRemind(today.plusDays(1), today.minusDays(20), today.minusDays(1), DayOfWeek.SUNDAY, 1))
        assertTrue(ReminderRule.shouldRemind(today, null, null, DayOfWeek.SUNDAY, 2))
    }

    @Test
    fun preflight() {
        val big = SourceFile("Movies/big.mp4", 5_000_000_000, 0)
        val plan = BackupPlan(listOf(PlanItem(SourceFile("a", 100_000_000, 0), ChangeKind.NEW, null)), 0, 0, listOf(big))
        val issues = Preflight.check(plan, freeBytes = 120_000_000, batteryPercent = 10, charging = false)
        assertTrue(issues.any { it is Issue.NotEnoughSpace })
        assertTrue(issues.any { it is Issue.BatteryTooLow })
        assertTrue(issues.any { it is Issue.TooLargeForDrive })
        val ok = Preflight.check(plan.copy(tooLarge = emptyList()), 10_000_000_000, 10, charging = true)
        assertTrue(ok.isEmpty())
        assertTrue(Preflight.check(plan.copy(tooLarge = emptyList()), null, 25, false).single() is Issue.BatteryLow)
        assertEquals(FileSystem.FAT32, Preflight.fileSystemOf("vfat"))
        assertEquals(FileSystem.EXFAT, Preflight.fileSystemOf("exfat"))
        assertNull(Preflight.maxFileSize(FileSystem.EXFAT))
        assertNull(Preflight.maxFileSize(FileSystem.EXFAT, encrypted = true))
    }

    @Test
    fun encryptedCopiesMustStillFitUnderTheFat32Limit() {
        val limit = Preflight.maxFileSize(FileSystem.FAT32, encrypted = true)!!
        assertTrue(limit + app.phone_usb_backup.core.crypto.Age.overhead(limit) <= BackupPlanner.FAT32_MAX_FILE)
        val nearlyFull = SourceFile("Movies/big.mp4", BackupPlanner.FAT32_MAX_FILE - 100, 1)
        assertEquals(listOf(nearlyFull), BackupPlanner.plan(listOf(nearlyFull), emptyMap(), limit).tooLarge)
        assertTrue(BackupPlanner.plan(listOf(nearlyFull), emptyMap(), Preflight.maxFileSize(FileSystem.FAT32)).tooLarge.isEmpty())
    }

    @Test
    fun manySmallFilesNeedRoomForTheirClusters() {
        // 10,000 files of 10 KB: 100 MB of data, but each takes at least a whole cluster on the drive.
        val small = (1..10_000).map { PlanItem(SourceFile("DCIM/$it.jpg", 10_000, 0), ChangeKind.NEW, null) }
        val plan = BackupPlan(small, 0, 0, emptyList())
        val issue = Preflight.check(plan, freeBytes = 400_000_000, batteryPercent = null, charging = false).single()
        assertTrue(issue is Issue.NotEnoughSpace)
        assertTrue((issue as Issue.NotEnoughSpace).needBytes > 10_000 * Preflight.PER_FILE_BYTES)
        assertTrue(Preflight.check(plan, freeBytes = 1_000_000_000, batteryPercent = null, charging = false).isEmpty())
    }

    @Test
    fun settingsCodecRoundTrips() {
        val s = Settings(
            setupDone = true, driveUri = "content://x/tree/1%3A", driveId = "abc", driveLabel = "SANDISK",
            phoneName = "Ana\nPhone", folders = listOf("DCIM", "Documents"), excludes = emptyList(),
            reminderEnabled = false, reminderWeeks = 2, reminderDay = DayOfWeek.MONDAY, largeText = true,
            soundWhenDone = false, theme = ThemeMode.DARK, highContrast = true, speakWhenDone = true, pinHash = "pbkdf2\$1\$a\$b",
        )
        assertEquals(s, SettingsCodec.decode(SettingsCodec.encode(s)))
        assertEquals(Settings(), SettingsCodec.decode(null))
        assertEquals(Settings(), SettingsCodec.decode(SettingsCodec.encode(Settings())))
    }

    @Test
    fun guardFlagsRiskyChangesOnly() {
        val s = Settings(folders = listOf("DCIM"), pinHash = "h")
        assertTrue(SettingsGuard.riskyChanges(s, s.copy(largeText = true, reminderDay = DayOfWeek.MONDAY, highContrast = true, speakWhenDone = true)).isEmpty())
        assertEquals(setOf(RiskyChange.FOLDERS), SettingsGuard.riskyChanges(s, s.copy(folders = emptyList())))
        assertEquals(setOf(RiskyChange.REMINDER_WEAKER), SettingsGuard.riskyChanges(s, s.copy(reminderWeeks = 4)))
        assertTrue(SettingsGuard.riskyChanges(s.copy(reminderWeeks = 4), s).isEmpty()) // more frequent is fine
        assertEquals(setOf(RiskyChange.PROTECTION_OFF), SettingsGuard.riskyChanges(s, s.copy(pinHash = null)))
        assertTrue(SettingsGuard.riskyChanges(s, s.copy(phoneName = "Ana")).isEmpty()) // first name, set during setup
        val named = s.copy(phoneName = "Ana")
        assertEquals(setOf(RiskyChange.PHONE_NAME), SettingsGuard.riskyChanges(named, named.copy(phoneName = "Ana 2")))
        assertFalse(SettingsGuard.allowed(s, s.copy(driveId = "x"), unlocked = false))
        assertTrue(SettingsGuard.allowed(s, s.copy(driveId = "x"), unlocked = true))
        assertTrue(SettingsGuard.allowed(s.copy(pinHash = null), s.copy(pinHash = null, driveId = "x"), unlocked = false))
    }

    @Test
    fun wrongPinsWaitLongerAndLongerUpToALimit() {
        val clock = FakeClock(0)
        val a = app.phone_usb_backup.core.settings.PinAttempts(clock)
        repeat(4) { a.failed() }
        assertEquals(0, a.waitMs())
        a.failed()
        assertEquals(30_000, a.waitMs())
        a.failed()
        assertEquals(60_000, a.waitMs())
        repeat(10) { a.failed() }
        assertEquals(15 * 60_000L, a.waitMs())
        clock.t += 15 * 60_000L
        assertEquals(0, a.waitMs())
        a.succeeded()
        a.failed()
        assertEquals(0, a.waitMs())
    }

    @Test
    fun wrongPinsAreRememberedAcrossRestarts() {
        val clock = FakeClock(0)
        val saved = object : app.phone_usb_backup.core.settings.PinAttempts.Store {
            var value: Pair<Int, Long>? = null
            override fun load() = value
            override fun save(fails: Int, until: Long) {
                value = fails to until
            }
        }
        val a = app.phone_usb_backup.core.settings.PinAttempts(clock, saved)
        repeat(5) { a.failed() }
        // The app is closed and opened again: the wait goes on, and the next wrong PIN doubles it.
        val b = app.phone_usb_backup.core.settings.PinAttempts(clock, saved)
        assertEquals(30_000, b.waitMs())
        b.failed()
        assertEquals(60_000, b.waitMs())
        // A clock turned back never makes the wait longer than the limit.
        clock.t -= 24 * 60 * 60_000L
        assertEquals(15 * 60_000L, b.waitMs())
        b.succeeded()
        assertEquals(0, app.phone_usb_backup.core.settings.PinAttempts(clock, saved).waitMs())
    }

    @Test
    fun remindersAreCheckedInTheDaytime() {
        val zone = java.time.ZoneId.of("Europe/Madrid")
        fun at(h: Int, m: Int) = java.time.LocalDate.of(2026, 12, 2).atTime(h, m).atZone(zone).toInstant().toEpochMilli()
        assertEquals(60 * 60_000L, ReminderRule.millisUntilHour(at(9, 0), zone))
        assertEquals(8 * 60 * 60_000L, ReminderRule.millisUntilHour(at(2, 0), zone)) // set up at 2 am: first check at 10
        assertEquals(23 * 60 * 60_000L, ReminderRule.millisUntilHour(at(11, 0), zone))
        assertEquals(24 * 60 * 60_000L, ReminderRule.millisUntilHour(at(10, 0), zone))
        assertTrue(ReminderRule.isDaytime(java.time.LocalTime.of(10, 30)))
        assertFalse(ReminderRule.isDaytime(java.time.LocalTime.of(3, 0)))
        assertFalse(ReminderRule.isDaytime(java.time.LocalTime.of(21, 0)))
    }

    @Test
    fun pinHashing() {
        var seed: Byte = 0
        val hasher = PinHasher({ n -> ByteArray(n) { seed++ } }, iterations = 1000)
        val h = hasher.hash("1234")
        assertTrue(hasher.verify("1234", h))
        assertFalse(hasher.verify("4321", h))
        assertFalse(hasher.verify("1234", null))
        assertFalse(hasher.verify("1234", "garbage"))
        assertTrue(PinHasher.isValid("0000"))
        assertFalse(PinHasher.isValid("12a4"))
        assertFalse(PinHasher.isValid("123"))
    }

    @Test
    fun helperLockExpires() {
        val clock = FakeClock(0)
        val lock = HelperLock(clock, 1000)
        assertFalse(lock.isUnlocked())
        lock.unlock()
        assertTrue(lock.isUnlocked())
        clock.t = 1000
        assertFalse(lock.isUnlocked())
    }

    @Test
    fun helperLockLocksWhenTheClockGoesBackwards() {
        val clock = FakeClock(1_000_000)
        val lock = HelperLock(clock, 1000)
        lock.unlock()
        assertEquals(1000, lock.remainingMs())
        clock.t -= 1 // a tiny step back is already more time left than allowed
        assertFalse(lock.isUnlocked())
        assertEquals(0, lock.remainingMs())
        clock.t = 0 // e.g. 1970 for a moment
        assertFalse(lock.isUnlocked())
        clock.t = 1_000_500 // back to normal within the old window: still locked, helper mode is over
        assertFalse(lock.isUnlocked())
        lock.unlock() // the PIN opens it again as usual
        assertTrue(lock.isUnlocked())
    }

    @Test
    fun defaultFoldersOnlyThoseThatExist() {
        val present = setOf("DCIM", "Download", "Android/media/com.whatsapp/WhatsApp/Media", "Music")
        assertEquals(listOf("DCIM", "Android/media/com.whatsapp/WhatsApp/Media", "Download", "Music"), FolderCategory.defaults { it in present })
        assertEquals(FolderCategory.WHATSAPP, FolderCategory.of("WhatsApp/Media"))
        assertEquals(FolderCategory.WHATSAPP_BUSINESS, FolderCategory.of("Android/media/com.whatsapp.w4b/WhatsApp Business/Media"))
    }

    @Test
    fun timeEstimate() {
        val clock = FakeClock(0)
        val est = TimeEstimator(clock).also { it.start() }
        assertNull(est.secondsLeft(10, 100, 1, 10))
        clock.t = 10_000
        val left = est.secondsLeft(50, 100, 5, 10)!!
        assertTrue(left in 9..11, "got $left")
    }
}
