package app.phone_usb_backup.backup

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import app.phone_usb_backup.R
import app.phone_usb_backup.core.DriveCheck
import app.phone_usb_backup.data.SettingsRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * A drive was plugged in. If it is the person's backup drive, ask "Back up now?" with a notification; when the drive
 * goes away again, withdraw it. (The media broadcasts are among those apps may still receive from the manifest.)
 */
class DriveMountedReceiver : BroadcastReceiver() {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps {
        fun settings(): SettingsRepository
        fun controller(): BackupController
    }

    override fun onReceive(context: Context, intent: Intent) {
        val mounted = intent.action == Intent.ACTION_MEDIA_MOUNTED
        if (!mounted && intent.action !in REMOVED) return
        val pending = goAsync()
        val deps = EntryPointAccessors.fromApplication(context.applicationContext, Deps::class.java)
        CoroutineScope(Dispatchers.IO).launch {
            try {
                // The documents provider can lag a moment behind the mount.
                delay(1500)
                val settings = deps.settings().current()
                if (!mounted) {
                    // Some drive went away: if it was the backup drive, "Back up now?" makes no sense any more.
                    if (deps.controller().driveStatus(settings).check != DriveCheck.OK) {
                        NotificationManagerCompat.from(context).cancel(Notifications.ID_DRIVE)
                    }
                    return@launch
                }
                if (!Notifications.appVisible && settings.setupDone && !deps.controller().isBusy && deps.controller().driveStatus(settings).check == DriveCheck.OK) {
                    Notifications.post(
                        context, Notifications.ID_DRIVE, Notifications.CHANNEL_DRIVE,
                        context.getString(R.string.plugin_title), context.getString(R.string.plugin_text), promptBackup = true,
                        timeoutMs = PROMPT_TIMEOUT_MS,
                    )
                }
            } catch (e: Exception) {
                // Never crash the app from the background over an optional prompt.
                Log.w("DriveMountedReceiver", "Drive check failed", e)
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        val REMOVED = setOf(
            Intent.ACTION_MEDIA_UNMOUNTED, Intent.ACTION_MEDIA_EJECT, Intent.ACTION_MEDIA_REMOVED, Intent.ACTION_MEDIA_BAD_REMOVAL,
        )

        /** A forgotten prompt goes away by itself: the drive has probably been unplugged meanwhile. */
        const val PROMPT_TIMEOUT_MS = 30 * 60_000L
    }
}
