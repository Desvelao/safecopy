package app.phone_usb_backup.core.settings

import app.phone_usb_backup.core.Clock
import app.phone_usb_backup.core.RandomSource
import java.security.MessageDigest
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Hashes the helper PIN with PBKDF2, so the PIN itself is never stored. */
class PinHasher(private val random: RandomSource, private val iterations: Int = 120_000) {
    fun hash(pin: String): String {
        val salt = random.bytes(16)
        return "pbkdf2$$iterations$${b64(salt)}$${b64(derive(pin, salt, iterations))}"
    }

    fun verify(pin: String, stored: String?): Boolean {
        val parts = stored?.split('$') ?: return false
        if (parts.size != 4 || parts[0] != "pbkdf2") return false
        val iter = parts[1].toIntOrNull() ?: return false
        val salt = runCatching { Base64.getDecoder().decode(parts[2]) }.getOrNull() ?: return false
        val expected = runCatching { Base64.getDecoder().decode(parts[3]) }.getOrNull() ?: return false
        return MessageDigest.isEqual(expected, derive(pin, salt, iter))
    }

    private fun derive(pin: String, salt: ByteArray, iter: Int): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(pin.toCharArray(), salt, iter, 256)).encoded

    private fun b64(b: ByteArray) = Base64.getEncoder().withoutPadding().encodeToString(b)

    companion object {
        /** 4 to 8 digits. */
        fun isValid(pin: String): Boolean = pin.length in 4..8 && pin.all { it in '0'..'9' }
    }
}

/** Helper mode: unlocked by the PIN, locks again by itself after [timeoutMs]. */
class HelperLock(private val clock: Clock, private val timeoutMs: Long = 5 * 60_000L) {
    private var until = 0L

    fun unlock() {
        until = clock.now() + timeoutMs
    }

    fun lock() {
        until = 0L
    }

    /**
     * Unlocked while the time left is between zero and [timeoutMs]. More than [timeoutMs] left means the clock went
     * backwards (changed by hand, or corrected by the network): lock for good rather than stay open until it
     * catches up.
     */
    fun isUnlocked(): Boolean {
        val left = until - clock.now()
        if (left > timeoutMs) lock()
        return left in 1..timeoutMs
    }

    fun remainingMs(): Long = if (isUnlocked()) until - clock.now() else 0
}

/** What happened when the helper typed the PIN. */
sealed interface UnlockResult {
    data object Ok : UnlockResult
    data object Wrong : UnlockResult

    /** Too many wrong PINs: no more tries for [ms] milliseconds. */
    data class Wait(val ms: Long) : UnlockResult
}

/**
 * Slows down guessing: the first [free] wrong PINs cost nothing, then each wrong PIN locks the dialog for
 * [firstWaitMs], doubling up to [maxWaitMs]. A right PIN starts over. (A 4-digit PIN has only 10,000 values.)
 */
class PinAttempts(
    private val clock: Clock,
    /** Keeps the count and the wait, so closing the app does not give the free tries back. */
    private val store: Store = Store.NONE,
    private val free: Int = 5,
    private val firstWaitMs: Long = 30_000L,
    private val maxWaitMs: Long = 15 * 60_000L,
) {
    interface Store {
        /** The saved wrong-PIN count and the time the wait ends, or null when nothing was saved. */
        fun load(): Pair<Int, Long>?

        fun save(fails: Int, until: Long)

        companion object {
            val NONE = object : Store {
                override fun load(): Pair<Int, Long>? = null
                override fun save(fails: Int, until: Long) {}
            }
        }
    }

    private var fails = 0
    private var until = 0L

    init {
        store.load()?.let { (f, u) ->
            fails = f.coerceAtLeast(0)
            until = u
        }
    }

    /** Never more than the longest wait, even when the clock was turned back. */
    fun waitMs(): Long = if (until == 0L) 0 else (until - clock.now()).coerceIn(0, maxWaitMs)

    fun failed() {
        fails++
        if (fails >= free) {
            val doublings = (fails - free).coerceAtMost(20)
            until = clock.now() + minOf(firstWaitMs shl doublings, maxWaitMs)
        }
        store.save(fails, until)
    }

    fun succeeded() {
        fails = 0
        until = 0L
        store.save(0, 0L)
    }
}
