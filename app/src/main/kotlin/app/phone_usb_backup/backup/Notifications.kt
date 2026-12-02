package app.phone_usb_backup.backup

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.phone_usb_backup.MainActivity
import app.phone_usb_backup.R

object Notifications {
    /** True while a screen of the app is visible; the plug-in prompt is then a dialog instead of a notification. */
    @Volatile
    var appVisible = false

    const val CHANNEL_RUN = "run"
    const val CHANNEL_REMINDER = "reminder"
    const val CHANNEL_DRIVE = "drive"
    /** Results that need the person (stopped, failed, files left out): heard, unlike the quiet progress channel. */
    const val CHANNEL_RESULT = "result"
    const val ID_RUN = 1
    const val ID_REMINDER = 2
    const val ID_DRIVE = 3
    /** How the last run ended (also "paused by Android's time limit"); one at a time. */
    const val ID_RESULT = 4
    const val EXTRA_PROMPT_BACKUP = "prompt_backup"

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannels(
            listOf(
                NotificationChannel(CHANNEL_RUN, context.getString(R.string.channel_run), NotificationManager.IMPORTANCE_LOW),
                NotificationChannel(CHANNEL_REMINDER, context.getString(R.string.channel_reminder), NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel(CHANNEL_DRIVE, context.getString(R.string.channel_drive), NotificationManager.IMPORTANCE_HIGH),
                NotificationChannel(CHANNEL_RESULT, context.getString(R.string.channel_result), NotificationManager.IMPORTANCE_DEFAULT),
            ),
        )
    }

    fun openApp(context: Context, promptBackup: Boolean = false): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(EXTRA_PROMPT_BACKUP, promptBackup)
        return PendingIntent.getActivity(
            context, if (promptBackup) 1 else 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    /** False when the permission is missing or the person turned the app's notifications off. */
    fun canPost(context: Context): Boolean =
        (
            Build.VERSION.SDK_INT < 33 ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            ) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled()

    /** Posts a notification; returns false when it could not be shown. */
    fun post(
        context: Context, id: Int, channel: String, title: String, text: String, promptBackup: Boolean = false,
        /** Removes the notification by itself after this long (0 = never). */
        timeoutMs: Long = 0,
    ): Boolean {
        if (!canPost(context)) return false
        val n = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openApp(context, promptBackup))
            .setAutoCancel(true)
            .apply { if (timeoutMs > 0) setTimeoutAfter(timeoutMs) }
            .build()
        return try {
            NotificationManagerCompat.from(context).notify(id, n)
            true
        } catch (_: SecurityException) {
            false // Permission withdrawn between the check and the call.
        }
    }
}
