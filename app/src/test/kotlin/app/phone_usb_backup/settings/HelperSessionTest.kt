package app.phone_usb_backup.settings

import app.phone_usb_backup.core.Clock
import app.phone_usb_backup.core.settings.PinAttempts
import app.phone_usb_backup.core.settings.PinHasher
import app.phone_usb_backup.core.settings.UnlockResult
import app.phone_usb_backup.data.FakeSettingsDao
import app.phone_usb_backup.data.SettingsRepository
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HelperSessionTest {
    private var now = 1_000_000L
    private val clock = Clock { now }
    private val hasher = PinHasher({ n -> ByteArray(n) { it.toByte() } }, iterations = 1000)

    private suspend fun session(scope: TestScope, pin: String? = "1234"): HelperSession {
        val repo = SettingsRepository(FakeSettingsDao(), clock, scope.backgroundScope)
        if (pin != null) repo.update(true) { it.copy(pinHash = hasher.hash(pin)) }
        return HelperSession(clock, hasher, repo, scope.backgroundScope, PinAttempts.Store.NONE)
    }

    @Test
    fun withoutAPinRiskySettingsAreOpen() = runTest {
        assertTrue(session(this, pin = null).canChangeRisky())
    }

    @Test
    fun theRightPinUnlocksForFiveMinutes() = runTest {
        val s = session(this)
        assertEquals(UnlockResult.Wrong, s.unlock("0000"))
        assertFalse(s.canChangeRisky())
        assertEquals(UnlockResult.Ok, s.unlock("1234"))
        assertTrue(s.unlocked.value)
        assertTrue(s.canChangeRisky())

        now += 5 * 60_000L - 1
        advanceTimeBy(5 * 60_000L - 1)
        assertTrue(s.unlocked.value)
        now += 2
        advanceTimeBy(1_001)
        runCurrent()
        assertFalse(s.unlocked.value)
        assertFalse(s.canChangeRisky())
    }

    @Test
    fun locksSoonAfterWakingWhenTheTimeRanOutDuringSleep() = runTest {
        val s = session(this)
        s.startSession()
        // The phone slept: the wall clock moved on, the coroutine timer barely did.
        now += 10 * 60_000L
        advanceTimeBy(1_001)
        runCurrent()
        assertFalse(s.unlocked.value)
    }

    @Test
    fun tooManyWrongPinsMakeTheHelperWait() = runTest {
        val s = session(this)
        repeat(4) { assertEquals(UnlockResult.Wrong, s.unlock("0000")) }
        assertEquals(UnlockResult.Wait(30_000), s.unlock("0000"))
        assertEquals(UnlockResult.Wait(30_000), s.unlock("1234")) // even the right PIN waits
        assertFalse(s.unlocked.value)
        now += 30_000
        assertEquals(UnlockResult.Ok, s.unlock("1234"))
    }

    @Test
    fun lockNowEndsHelperMode() = runTest {
        val s = session(this)
        s.startSession()
        s.lockNow()
        assertFalse(s.unlocked.value)
        assertFalse(s.canChangeRisky())
    }
}
