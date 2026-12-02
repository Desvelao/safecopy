package app.phone_usb_backup.core

import app.phone_usb_backup.core.settings.RiskyChange
import app.phone_usb_backup.core.settings.Settings
import app.phone_usb_backup.core.settings.SettingsCodec
import app.phone_usb_backup.core.settings.SettingsGuard
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RotationTest {
    private val today = LocalDate.of(2026, 12, 2)

    @Test
    fun swapIsDueWhenTheOtherDriveWasLeftTooLong() {
        val a = "a"
        val b = "b"
        // A got today's backup; B's last one is 15 days old: with a 2-week swap, use B next.
        assertEquals(b, RotationRule.swapDue(mapOf(a to today, b to today.minusDays(15)), a, today, 2))
        assertNull(RotationRule.swapDue(mapOf(a to today, b to today.minusDays(10)), a, today, 2))
        // B already has the newer backup: A is the one being filled again, no swap message.
        assertNull(RotationRule.swapDue(mapOf(a to today.minusDays(20), b to today.minusDays(1)), a, today, 2))
        // A new second drive that never had a backup is due straight away; one drive alone never is.
        assertEquals(b, RotationRule.swapDue(mapOf(a to today, b to null), a, today, 2))
        assertNull(RotationRule.swapDue(mapOf(a to today), a, today, 2))
        // The drive in use never had a backup: keep using it.
        assertNull(RotationRule.swapDue(mapOf(a to null, b to today), a, today, 2))
    }

    @Test
    fun theDriveWithTheOldestBackupGoesFirst() {
        assertEquals("b", RotationRule.oldest(mapOf("a" to today, "b" to today.minusDays(3))))
        assertEquals("b", RotationRule.oldest(mapOf("a" to today, "b" to null)))
    }

    @Test
    fun eitherRegisteredDriveIsYours() {
        val m = DriveMarker("b", "Phone", "2026-12-01")
        assertEquals(DriveCheck.OK, DriveIdentity.check(true, m, listOf("a", "b")))
        assertEquals(DriveCheck.NOT_YOURS, DriveIdentity.check(true, m, listOf("a")))
        assertEquals(DriveCheck.NEW_DRIVE, DriveIdentity.check(true, null, emptyList()))
        assertEquals(DriveCheck.MISSING, DriveIdentity.check(false, m, listOf("b")))
    }

    @Test
    fun secondDriveSettingsRoundTripAndAreProtected() {
        val s = Settings(driveUri = "u1", driveId = "a", drive2Uri = "u2", drive2Id = "b", drive2Label = "SANDISK", swapWeeks = 4, pinHash = "h")
        assertEquals(s, SettingsCodec.decode(SettingsCodec.encode(s)))
        assertEquals(listOf(1, 2), s.drives.map { it.slot })
        val one = s.copy(drive2Uri = null, drive2Id = null)
        assertEquals(setOf(RiskyChange.DRIVE), SettingsGuard.riskyChanges(s, one))
        assertEquals(setOf(RiskyChange.REMINDER_WEAKER), SettingsGuard.riskyChanges(one, one.copy(swapWeeks = 8)))
        assertEquals(emptySet(), SettingsGuard.riskyChanges(one, one.copy(swapWeeks = 1)))
    }

    @Test
    fun encryptionSettingsRoundTripAndAreProtected() {
        val s = Settings(encrypt = true, ageRecipient = "age1x", keyFile = "YWdl", keyCreated = "2026-12-02", pinHash = "h")
        assertEquals(s, SettingsCodec.decode(SettingsCodec.encode(s)))
        assertEquals(setOf(RiskyChange.ENCRYPTION), SettingsGuard.riskyChanges(s, s.copy(encrypt = false)))
        assertEquals(setOf(RiskyChange.ENCRYPTION), SettingsGuard.riskyChanges(s, s.copy(keyFile = "b3RoZXI")))
        assertEquals(emptySet(), SettingsGuard.riskyChanges(s, s.copy(largeText = true)))
    }
}
