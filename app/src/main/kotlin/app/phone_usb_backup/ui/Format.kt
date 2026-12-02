package app.phone_usb_backup.ui

import android.content.Context
import android.text.format.Formatter
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import app.phone_usb_backup.R
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale

fun formatSize(context: Context, bytes: Long): String = Formatter.formatShortFileSize(context, bytes)

@Composable
fun size(bytes: Long): String = formatSize(LocalContext.current, bytes)

/** "less than a minute", "3 minutes", "1 hour 20 minutes". */
@Composable
fun duration(seconds: Long): String {
    val minutes = ((seconds + 59) / 60).toInt()
    return when {
        seconds < 60 -> stringResource(R.string.duration_under_minute)
        minutes < 60 -> pluralStringResource(R.plurals.duration_minutes, minutes, minutes)
        else -> {
            val h = minutes / 60
            val m = minutes % 60
            val hours = pluralStringResource(R.plurals.duration_hours, h, h)
            if (m == 0) hours else hours + " " + pluralStringResource(R.plurals.duration_minutes, m, m)
        }
    }
}

/** A count with the language's digit grouping: "2,300", "2.300". */
fun formatCount(n: Int, locale: java.util.Locale): String = java.text.NumberFormat.getIntegerInstance(locale).format(n)

/** The same, in the app's current language. */
@Composable
fun formatCount(n: Int): String = formatCount(n, currentLocale())

/** "Today, 00:48", "Yesterday, 18:10", "Saturday 28 November" (in the order and words of the language). */
@Composable
fun friendlyDate(millis: Long): String {
    val locale = currentLocale()
    val zone = ZoneId.systemDefault()
    val t = Instant.ofEpochMilli(millis).atZone(zone)
    val today = LocalDate.now(zone)
    val time = t.toLocalTime().format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale))
    return when (t.toLocalDate()) {
        today -> stringResource(R.string.date_today, time)
        today.minusDays(1) -> stringResource(R.string.date_yesterday, time)
        else -> {
            // Each language orders and joins these its own way ("sábado, 28 de noviembre", "Samstag, 28. November").
            val skeleton = if (t.year == today.year) "EEEEdMMMM" else "dMMMMyyyy"
            val pattern = android.text.format.DateFormat.getBestDateTimePattern(locale, skeleton)
            t.format(DateTimeFormatter.ofPattern(pattern, locale)).replaceFirstChar { it.titlecase(locale) }
        }
    }
}

/** The weekday as a label ("Sunday", "Domingo"); inside a sentence use [weekdayInSentence] ("domingo"). */
@Composable
fun weekdayName(day: DayOfWeek): String = weekdayInSentence(day).replaceFirstChar { it.titlecase(currentLocale()) }

@Composable
fun weekdayInSentence(day: DayOfWeek): String = day.getDisplayName(TextStyle.FULL, currentLocale())

/** The helper's interval: "Off", "Every week", "Every 2 weeks". */
@Composable
fun reminderInterval(enabled: Boolean, weeks: Int): String = when {
    !enabled -> stringResource(R.string.reminder_off)
    weeks == 1 -> stringResource(R.string.reminder_weekly)
    else -> stringResource(R.string.reminder_weeks, weeks)
}

@Composable
fun currentLocale(): Locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]

@Composable
fun reminderText(enabled: Boolean, weeks: Int, day: DayOfWeek): String = when {
    !enabled -> stringResource(R.string.reminder_off)
    weeks == 1 -> stringResource(R.string.reminder_every_day_name, weekdayInSentence(day))
    else -> stringResource(R.string.reminder_every_weeks_on, weeks, weekdayInSentence(day))
}
