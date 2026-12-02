package app.phone_usb_backup.reminder

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.phone_usb_backup.R
import app.phone_usb_backup.core.RotationRule
import app.phone_usb_backup.ui.driveName
import app.phone_usb_backup.backup.Notifications
import app.phone_usb_backup.core.Clock
import app.phone_usb_backup.core.ReminderRule
import app.phone_usb_backup.core.toLocalDate
import app.phone_usb_backup.data.RunDao
import app.phone_usb_backup.data.SettingsRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/** Checks once a day whether a backup is due and posts "Time to back up — plug in your USB". */
class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps {
        fun settings(): SettingsRepository
        fun runs(): RunDao
        fun clock(): Clock
        fun zone(): ZoneId
    }

    override suspend fun doWork(): Result {
        val deps = EntryPointAccessors.fromApplication(applicationContext, Deps::class.java)
        val settings = deps.settings().current()
        if (!settings.setupDone || !settings.reminderEnabled) return Result.success()
        val zone = deps.zone()
        // Android may run the check late (Doze): never make a sound at night; tomorrow's check catches up.
        if (!ReminderRule.isDaytime(java.time.Instant.ofEpochMilli(deps.clock().now()).atZone(zone).toLocalTime())) return Result.success()
        val today = deps.clock().now().toLocalDate(zone)
        val good = deps.runs().goodBackups()
        val lastGood = good.firstOrNull()?.startedAt?.toLocalDate(zone)
        val prefs = applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val lastReminded = prefs.getString(KEY_LAST, null)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        // Drive rotation: the drive to use next, when it is time to swap (runs from before rotation used drive A).
        val swapTo = if (!settings.rotating || good.isEmpty()) null else {
            val driveOf = { r: app.phone_usb_backup.data.BackupRunEntity -> r.driveId ?: settings.driveId }
            val last = settings.drives.associate { d -> d.id to good.firstOrNull { driveOf(it) == d.id }?.startedAt?.toLocalDate(zone) }
            RotationRule.swapDue(last, driveOf(good.first()) ?: "", today, settings.swapWeeks)?.let { id -> settings.drives.firstOrNull { it.id == id } }
        }
        val due = ReminderRule.shouldRemind(today, lastGood, lastReminded, settings.reminderDay, settings.reminderWeeks)
        // A swap that is due is worth a reminder on the chosen day, even when a backup is not.
        val swapDay = swapTo != null && today.dayOfWeek == settings.reminderDay && lastReminded != today
        if (due || swapDay) {
            val text = swapTo?.let { applicationContext.getString(R.string.reminder_text_drive, driveName(applicationContext, it)) }
                ?: applicationContext.getString(R.string.reminder_text)
            val title = applicationContext.getString(if (!due) R.string.swap_notice_title else R.string.reminder_title)
            val posted = Notifications.post(
                applicationContext, Notifications.ID_REMINDER, Notifications.CHANNEL_REMINDER, title, text,
            )
            // Only a reminder that was really shown counts; with notifications blocked, try again next time.
            if (posted) prefs.edit().putString(KEY_LAST, today.toString()).apply()
        }
        return Result.success()
    }

    companion object {
        // A new name, so phones that scheduled the old check at "setup time + 1 hour" move to the daytime one.
        private const val WORK = "reminder-daytime"
        private const val OLD_WORK = "reminder"
        private const val PREFS = "reminder"
        private const val KEY_LAST = "last_reminded"

        /** Daily check, first run at the next [ReminderRule.CHECK_HOUR] o'clock so it stays in the daytime. */
        fun schedule(context: Context, enabled: Boolean, now: Long, zone: ZoneId) {
            val wm = WorkManager.getInstance(context)
            wm.cancelUniqueWork(OLD_WORK)
            if (enabled) {
                wm.enqueueUniquePeriodicWork(
                    WORK, ExistingPeriodicWorkPolicy.KEEP,
                    PeriodicWorkRequestBuilder<ReminderWorker>(1, TimeUnit.DAYS)
                        .setInitialDelay(ReminderRule.millisUntilHour(now, zone), TimeUnit.MILLISECONDS).build(),
                )
            } else {
                wm.cancelUniqueWork(WORK)
            }
        }
    }
}
