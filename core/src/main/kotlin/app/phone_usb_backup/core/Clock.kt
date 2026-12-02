package app.phone_usb_backup.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Time source, injected so tests are deterministic. */
fun interface Clock {
    fun now(): Long

    companion object {
        val SYSTEM = Clock { System.currentTimeMillis() }
    }
}

/** Random bytes source, injected so tests are deterministic. */
fun interface RandomSource {
    fun bytes(count: Int): ByteArray

    companion object {
        val SECURE = RandomSource { n -> ByteArray(n).also { java.security.SecureRandom().nextBytes(it) } }
    }
}

fun Long.toLocalDate(zone: ZoneId): LocalDate = Instant.ofEpochMilli(this).atZone(zone).toLocalDate()
