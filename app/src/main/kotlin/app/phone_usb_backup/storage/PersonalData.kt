package app.phone_usb_backup.storage

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.util.Log
import androidx.core.content.ContextCompat
import app.phone_usb_backup.R
import app.phone_usb_backup.core.CalEvent
import app.phone_usb_backup.core.ExportKind
import app.phone_usb_backup.core.IcsWriter
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayOutputStream
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException

/** Reads the phone's contacts and calendar for saving to the drive. Nothing here changes them. */
class PersonalData @Inject constructor(@ApplicationContext private val context: Context) {
    fun permission(kind: ExportKind): String = when (kind) {
        ExportKind.CONTACTS -> Manifest.permission.READ_CONTACTS
        ExportKind.CALENDAR -> Manifest.permission.READ_CALENDAR
    }

    fun allowed(kind: ExportKind): Boolean =
        ContextCompat.checkSelfPermission(context, permission(kind)) == PackageManager.PERMISSION_GRANTED

    /** The export's bytes; null without the permission, empty when there is nothing to save. */
    fun read(kind: ExportKind): ByteArray? {
        if (!allowed(kind)) return null
        return when (kind) {
            ExportKind.CONTACTS -> contactsVcf()
            ExportKind.CALENDAR -> calendarEvents().let { if (it.isEmpty()) ByteArray(0) else IcsWriter.write(it, context.getString(R.string.app_name)).toByteArray() }
        }
    }

    /**
     * Every contact as vCard, made by Android's own composer (the format the Contacts app imports), photos included.
     * One contact at a time: a single URI with every lookup key can grow too long.
     */
    private fun contactsVcf(): ByteArray {
        val resolver = context.contentResolver
        val out = ByteArrayOutputStream()
        var skipped = 0
        resolver.query(
            ContactsContract.Contacts.CONTENT_URI, arrayOf(ContactsContract.Contacts.LOOKUP_KEY), null, null,
            ContactsContract.Contacts._ID,
        )?.use { c ->
            while (c.moveToNext()) {
                val key = c.getString(0) ?: continue
                val uri = Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_VCARD_URI, Uri.encode(key))
                // One contact that cannot be read (deleted meanwhile, a broken photo) is skipped: the others are saved.
                try {
                    resolver.openInputStream(uri)?.use { out.write(it.readBytes()) }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    skipped++
                }
            }
        }
        if (skipped > 0) Log.w(TAG, "contacts export: skipped $skipped unreadable contact(s)")
        return out.toByteArray()
    }

    private fun calendarEvents(): List<CalEvent> {
        val resolver = context.contentResolver
        val reminders = HashMap<Long, MutableList<Int>>()
        resolver.query(
            CalendarContract.Reminders.CONTENT_URI,
            arrayOf(CalendarContract.Reminders.EVENT_ID, CalendarContract.Reminders.MINUTES), null, null, null,
        )?.use { c ->
            while (c.moveToNext()) reminders.getOrPut(c.getLong(0)) { ArrayList() } += c.getInt(1)
        }
        class Row(val id: Long, val uid: String, val originalId: Long?, val event: CalEvent)
        val rows = ArrayList<Row>()
        val projection = arrayOf(
            CalendarContract.Events._ID, CalendarContract.Events.UID_2445, CalendarContract.Events.TITLE,
            CalendarContract.Events.DESCRIPTION, CalendarContract.Events.EVENT_LOCATION, CalendarContract.Events.DTSTART,
            CalendarContract.Events.DTEND, CalendarContract.Events.DURATION, CalendarContract.Events.ALL_DAY,
            CalendarContract.Events.EVENT_TIMEZONE, CalendarContract.Events.RRULE, CalendarContract.Events.RDATE,
            CalendarContract.Events.EXRULE, CalendarContract.Events.EXDATE, CalendarContract.Events.ORIGINAL_ID,
            CalendarContract.Events.ORIGINAL_INSTANCE_TIME, CalendarContract.Events.ORIGINAL_ALL_DAY, CalendarContract.Events.STATUS,
        )
        // Only the person's own calendars: read-only ones (contacts' birthdays, subscribed holidays) are made by the
        // phone or the account, and restoring them would add every birthday and holiday again as an ordinary event.
        val own = "${CalendarContract.Events.DELETED} = 0 AND " +
            "${CalendarContract.Events.CALENDAR_ACCESS_LEVEL} >= ${CalendarContract.Events.CAL_ACCESS_CONTRIBUTOR}"
        resolver.query(CalendarContract.Events.CONTENT_URI, projection, own, null, CalendarContract.Events._ID)?.use { c ->
            fun str(i: Int) = if (c.isNull(i)) null else c.getString(i)
            fun long(i: Int) = if (c.isNull(i)) null else c.getLong(i)
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val start = long(5) ?: continue
                val uid = str(1)?.takeIf { it.isNotBlank() } ?: "$id@${context.packageName}"
                rows += Row(
                    id, uid, long(14),
                    CalEvent(
                        uid = uid, title = str(2), description = str(3), location = str(4), startMillis = start,
                        endMillis = long(6), duration = str(7), allDay = c.getInt(8) == 1, timeZone = str(9),
                        rrule = str(10), rdate = str(11), exrule = str(12), exdate = str(13),
                        reminderMinutes = reminders[id].orEmpty(),
                        originalStartMillis = long(15), originalAllDay = c.getInt(16) == 1,
                        cancelled = c.getInt(17) == CalendarContract.Events.STATUS_CANCELED,
                    ),
                )
            }
        }
        // A changed or cancelled instance points at its series by row id; the file links them by the series' UID.
        val uidById = rows.associate { it.id to it.uid }
        return rows.map { r -> r.originalId?.let { o -> r.event.copy(originalUid = uidById[o]) } ?: r.event }
            .filter { !it.cancelled || it.originalUid != null }
    }

    private companion object {
        const val TAG = "PersonalData"
    }
}
