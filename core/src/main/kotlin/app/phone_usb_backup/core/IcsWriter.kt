package app.phone_usb_backup.core

import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * One calendar event as the phone stores it. Times are epoch milliseconds; all-day events are at UTC midnight.
 * [duration] is used by repeating events instead of [endMillis]. A changed instance of a repeating event has
 * [originalUid] (its series) and [originalStartMillis] (the instance it replaces); a [cancelled] one only removes
 * that instance from the series.
 */
data class CalEvent(
    val uid: String,
    val title: String? = null,
    val description: String? = null,
    val location: String? = null,
    val startMillis: Long,
    val endMillis: Long? = null,
    val duration: String? = null,
    val allDay: Boolean = false,
    val timeZone: String? = null,
    val rrule: String? = null,
    val rdate: String? = null,
    val exrule: String? = null,
    val exdate: String? = null,
    val reminderMinutes: List<Int> = emptyList(),
    val originalUid: String? = null,
    val originalStartMillis: Long? = null,
    val originalAllDay: Boolean = false,
    val cancelled: Boolean = false,
)

/**
 * Writes events as an iCalendar file (RFC 5545) that the phone's calendar app, Google Calendar, Apple Calendar
 * and Outlook can import. The same events always give the same text (DTSTAMP comes from the event, not the clock),
 * so an unchanged calendar is recognised and not saved again. Times keep the event's IANA time zone as TZID,
 * which those apps accept without a VTIMEZONE block, so repeating events stay at the same local time.
 */
object IcsWriter {
    private val UTC_TIME = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC)
    private val LOCAL_TIME = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")
    private val DATE = DateTimeFormatter.ofPattern("yyyyMMdd").withZone(ZoneOffset.UTC)

    fun write(events: List<CalEvent>, prodId: String): String {
        // Cancelled instances become EXDATEs of their series; they are not events of their own.
        val cancelled = events.filter { it.cancelled && it.originalUid != null && it.originalStartMillis != null }
            .groupBy({ it.originalUid!! }, { it.originalStartMillis!! })
        val lines = ArrayList<String>()
        lines += "BEGIN:VCALENDAR"
        lines += "VERSION:2.0"
        lines += "PRODID:-//${prodId.replace(Regex("[\\r\\n]"), " ")}//EN"
        lines += "CALSCALE:GREGORIAN"
        val shown = events.filter { !it.cancelled }
            .sortedWith(compareBy<CalEvent>({ it.originalUid ?: it.uid }, { it.originalStartMillis ?: Long.MIN_VALUE }, { it.startMillis }))
        for (e in shown) lines += vevent(e, cancelled[e.uid].orEmpty())
        lines += "END:VCALENDAR"
        return lines.joinToString("") { fold(it) + "\r\n" }
    }

    private fun vevent(e: CalEvent, cancelledStarts: List<Long>): List<String> {
        val zone = e.timeZone?.let { runCatching { ZoneId.of(it) }.getOrNull() }
        val out = ArrayList<String>()
        out += "BEGIN:VEVENT"
        out += "UID:" + text(e.originalUid ?: e.uid)
        out += "DTSTAMP:" + UTC_TIME.format(Instant.ofEpochMilli(e.startMillis))
        out += time("DTSTART", e.startMillis, e.allDay, zone)
        when {
            e.endMillis != null && (e.rrule == null || e.duration == null) -> out += time("DTEND", e.endMillis, e.allDay, zone)
            e.duration != null -> out += "DURATION:" + duration(e.duration)
        }
        if (e.originalUid != null && e.originalStartMillis != null) {
            out += time("RECURRENCE-ID", e.originalStartMillis, e.originalAllDay, zone)
        }
        e.title?.takeIf { it.isNotBlank() }?.let { out += "SUMMARY:" + text(it) }
        e.location?.takeIf { it.isNotBlank() }?.let { out += "LOCATION:" + text(it) }
        e.description?.takeIf { it.isNotBlank() }?.let { out += "DESCRIPTION:" + text(it) }
        e.rrule?.takeIf { it.isNotBlank() }?.let { out += "RRULE:" + it.trim() }
        e.exrule?.takeIf { it.isNotBlank() }?.let { out += "EXRULE:" + it.trim() }
        e.rdate?.takeIf { it.isNotBlank() }?.let { out += dateList("RDATE", it) }
        e.exdate?.takeIf { it.isNotBlank() }?.let { out += dateList("EXDATE", it) }
        for (start in cancelledStarts.sorted()) out += time("EXDATE", start, e.allDay, zone)
        for (m in e.reminderMinutes.filter { it >= 0 }.distinct().sorted()) {
            out += "BEGIN:VALARM"
            out += "ACTION:DISPLAY"
            out += "DESCRIPTION:" + text(e.title?.takeIf { it.isNotBlank() } ?: "Reminder")
            out += "TRIGGER:-PT${m}M"
            out += "END:VALARM"
        }
        out += "END:VEVENT"
        return out
    }

    /** A date (all-day), a local time with its zone, or a UTC time. */
    private fun time(name: String, millis: Long, allDay: Boolean, zone: ZoneId?): String {
        val instant = Instant.ofEpochMilli(millis)
        return when {
            allDay -> "$name;VALUE=DATE:" + DATE.format(instant)
            zone != null && zone.id != "UTC" -> "$name;TZID=${zone.id}:" + LOCAL_TIME.format(instant.atZone(zone))
            else -> "$name:" + UTC_TIME.format(instant)
        }
    }

    /**
     * Android stores RDATE/EXDATE as `20261209T100000Z,…`, `20261209,…` (all-day) or `Europe/Madrid;20261209T100000,…`.
     */
    private fun dateList(name: String, raw: String): String {
        val tz = raw.substringBefore(';', "").takeIf { raw.contains(';') }
        val values = raw.substringAfter(';').trim()
        return when {
            tz != null -> "$name;TZID=$tz:$values"
            values.split(',').all { it.trim().length == 8 } -> "$name;VALUE=DATE:$values"
            else -> "$name:$values"
        }
    }

    /** Android writes `P3600S`; iCalendar needs the time part marked: `PT3600S`. */
    private fun duration(d: String): String {
        val m = Regex("^([+-]?)P(\\d+)([HMS])$").find(d.trim()) ?: return d.trim()
        return "${m.groupValues[1]}PT${m.groupValues[2]}${m.groupValues[3]}"
    }

    private fun text(s: String): String =
        s.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace("\r\n", "\\n").replace("\n", "\\n").replace("\r", "\\n")

    /** Lines longer than 75 octets continue on the next line after a space; a character is never split. */
    internal fun fold(line: String): String {
        if (line.toByteArray(Charsets.UTF_8).size <= 75) return line
        val sb = StringBuilder()
        var octets = 0
        var limit = 75
        var i = 0
        while (i < line.length) {
            val cp = line.codePointAt(i)
            val chars = Character.charCount(cp)
            val size = String(Character.toChars(cp)).toByteArray(Charsets.UTF_8).size
            if (octets + size > limit) {
                sb.append("\r\n ")
                octets = 1
                limit = 75
            }
            sb.appendCodePoint(cp)
            octets += size
            i += chars
        }
        return sb.toString()
    }
}
