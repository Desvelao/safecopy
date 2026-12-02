package app.phone_usb_backup.core

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

enum class Light { GREEN, AMBER, RED }

/** How fresh the last good backup is, for the status line. */
object Freshness {
    fun light(lastGood: LocalDate?, today: LocalDate, intervalDays: Int): Light {
        lastGood ?: return Light.RED
        val days = ChronoUnit.DAYS.between(lastGood, today)
        return when {
            days <= intervalDays -> Light.GREEN
            days <= intervalDays * 2L -> Light.AMBER
            else -> Light.RED
        }
    }

    fun daysSince(last: LocalDate, today: LocalDate): Long = ChronoUnit.DAYS.between(last, today).coerceAtLeast(0)
}

/**
 * When to remind: on the chosen weekday once a backup is (nearly) due, and again every few days once it is
 * well overdue. Never twice on the same day.
 */
object ReminderRule {
    fun shouldRemind(
        today: LocalDate,
        lastGood: LocalDate?,
        lastReminded: LocalDate?,
        weekday: DayOfWeek,
        intervalWeeks: Int,
    ): Boolean {
        if (lastReminded == today) return false
        val interval = intervalWeeks.coerceAtLeast(1) * 7L
        val since = lastGood?.let { ChronoUnit.DAYS.between(it, today) } ?: Long.MAX_VALUE
        if (today.dayOfWeek == weekday && since >= interval - 3) return true
        val sinceReminded = lastReminded?.let { ChronoUnit.DAYS.between(it, today) } ?: Long.MAX_VALUE
        return since > interval + 7 && sinceReminded >= 3
    }

    /** The daily check runs at this hour, when the person is awake and can plug in the drive. */
    const val CHECK_HOUR = 10

    /** Reminders are only posted in the daytime, even if Android runs the check late. */
    fun isDaytime(time: LocalTime): Boolean = time.hour in 8..20

    /** Milliseconds from [now] to the next [hour]:00 local time (tomorrow if that hour has passed today). */
    fun millisUntilHour(now: Long, zone: ZoneId, hour: Int = CHECK_HOUR): Long {
        val current = Instant.ofEpochMilli(now).atZone(zone)
        var next = current.toLocalDate().atTime(hour, 0).atZone(zone)
        if (!next.isAfter(current)) next = current.toLocalDate().plusDays(1).atTime(hour, 0).atZone(zone)
        return next.toInstant().toEpochMilli() - now
    }
}
