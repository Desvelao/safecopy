package app.phone_usb_backup.settings

import app.phone_usb_backup.core.Clock
import app.phone_usb_backup.core.settings.HelperLock
import app.phone_usb_backup.core.settings.PinAttempts
import app.phone_usb_backup.core.settings.PinHasher
import app.phone_usb_backup.core.settings.UnlockResult
import app.phone_usb_backup.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** Helper mode: the PIN unlocks the risky settings for five minutes, then they lock again by themselves. */
@Singleton
class HelperSession @Inject constructor(
    clock: Clock,
    private val hasher: PinHasher,
    private val settings: SettingsRepository,
    private val scope: CoroutineScope,
    attemptStore: PinAttempts.Store,
) {
    private val lock = HelperLock(clock)
    private val attempts = PinAttempts(clock, attemptStore)
    private val _unlocked = MutableStateFlow(false)
    val unlocked: StateFlow<Boolean> = _unlocked
    private var timer: Job? = null

    /** True when no PIN is set (nothing to protect) or helper mode is on. */
    suspend fun canChangeRisky(): Boolean = !settings.current().protected || lock.isUnlocked()

    suspend fun unlock(pin: String): UnlockResult {
        attempts.waitMs().let { if (it > 0) return UnlockResult.Wait(it) }
        val hash = settings.current().pinHash
        // PBKDF2 with many iterations takes a noticeable time on slow phones: never on the main thread.
        if (!withContext(Dispatchers.Default) { hasher.verify(pin, hash) }) {
            attempts.failed()
            return attempts.waitMs().let { if (it > 0) UnlockResult.Wait(it) else UnlockResult.Wrong }
        }
        attempts.succeeded()
        startSession()
        return UnlockResult.Ok
    }

    /** Starts helper mode without a PIN (right after the helper sets one). */
    fun startSession() {
        lock.unlock()
        _unlocked.value = true
        timer?.cancel()
        timer = scope.launch {
            // delay() stops counting while the phone sleeps, but the lock follows the wall clock: wait in short steps,
            // so helper mode ends within a second of waking up once its five minutes are over.
            while (lock.isUnlocked()) delay(lock.remainingMs().coerceIn(1, 1_000))
            lockNow()
        }
    }

    fun lockNow() {
        lock.lock()
        _unlocked.value = false
        timer?.cancel()
    }

    fun remainingMs(): Long = lock.remainingMs()
}
