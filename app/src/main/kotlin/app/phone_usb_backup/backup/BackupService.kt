package app.phone_usb_backup.backup

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import app.phone_usb_backup.R
import app.phone_usb_backup.core.Problem
import app.phone_usb_backup.core.Progress
import app.phone_usb_backup.ui.formatCount
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

/** Keeps the copy alive while it runs: Android does not kill a foreground service midway. */
@AndroidEntryPoint
class BackupService : Service() {
    @Inject lateinit var controller: BackupController

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var wakeLock: PowerManager.WakeLock? = null
    private var started = false
    private var run: Job? = null

    /** A run is copying or checking (the result is not in yet). */
    private var executing = false

    /** Counts the runs this service started; the latest one owns the service. */
    private var latestRun = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            controller.cancel()
            return START_NOT_STICKY
        }
        try {
            ServiceCompat.startForeground(
                this, Notifications.ID_RUN, notification(null),
                if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0,
            )
        } catch (_: RuntimeException) {
            // ForegroundServiceStartNotAllowedException (e.g. the daily data-sync time is used up) or a missing grant.
            if (!executing) {
                controller.startFailed()
                if (!started) stopSelf()
            }
            return START_NOT_STICKY
        }
        // A start while a run is still copying is the same request twice. A start just after a run ended (the service
        // is still saying how it went) begins the new run here, or it would wait forever for a service that stops.
        if (executing) return START_NOT_STICKY
        if (!started) {
            started = true
            wakeLock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "app:backup").apply { acquire(6 * 60 * 60 * 1000L) }
            scope.launch {
                // Progress comes per file; Android drops notification updates past a few per second, so the bar would
                // stall or jump. One update a second is plenty.
                var lastPost = 0L
                controller.state.collectLatest { s ->
                    val now = SystemClock.elapsedRealtime()
                    if (s is RunState.Running && now - lastPost >= PROGRESS_INTERVAL_MS) {
                        lastPost = now
                        try {
                            NotificationManagerCompat.from(this@BackupService).notify(Notifications.ID_RUN, notification(s.progress))
                        } catch (_: SecurityException) {
                        }
                    }
                }
            }
        }
        executing = true
        val id = ++latestRun
        run = scope.launch {
            controller.execute()
            executing = false
            // Everything below runs on the main thread, like onStartCommand: a newer run started meanwhile is seen here,
            // and then this one leaves the service, its notification and the result to it.
            if (id != latestRun) return@launch
            ServiceCompat.stopForeground(this@BackupService, ServiceCompat.STOP_FOREGROUND_REMOVE)
            // The progress notification is gone: if the person is not looking at the app, say how it ended.
            // A pause for Android's time limit is announced by onTimeout.
            if (!Notifications.appVisible && problemOf(controller.state.value) != Problem.TIME_LIMIT) {
                val state = controller.state.value
                // A good result stays quiet; one that needs the person is heard.
                val channel = if (needsAttention(state)) Notifications.CHANNEL_RESULT else Notifications.CHANNEL_RUN
                resultMessage(this@BackupService, state)?.let { (title, text) ->
                    Notifications.post(this@BackupService, Notifications.ID_RESULT, channel, title, text)
                }
            }
            stopSelf() // this is the latest run (checked above), so nothing else needs the service
        }
        return START_NOT_STICKY
    }

    /**
     * Android 15+ allows a data-sync service about 6 hours a day and then calls this; a service that does not stop
     * within seconds crashes the app. Stop the copy the safe way (it continues next time) and say so.
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        controller.stopForTimeLimit()
        scope.launch {
            withTimeoutOrNull(3_000) { run?.join() } // the copy stops between two reads; never wait long
            ServiceCompat.stopForeground(this@BackupService, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            Notifications.post(
                this@BackupService, Notifications.ID_RESULT, Notifications.CHANNEL_RESULT,
                getString(R.string.done_stopped_title), getString(R.string.paused_time_limit_text),
            )
        }
    }

    private fun notification(p: Progress?): Notification {
        val stop = PendingIntent.getService(
            this, 0, Intent(this, BackupService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val b = NotificationCompat.Builder(this, Notifications.CHANNEL_RUN)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(if (controller.checking) R.string.check_progress_title else R.string.progress_title))
            .setContentText(getString(if (controller.checking) R.string.check_progress_subtitle else R.string.progress_subtitle))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(Notifications.openApp(this))
            .addAction(0, getString(R.string.progress_stop), stop)
        if (p != null) {
            b.setProgress(1000, (p.fraction * 1000).toInt(), false)
            val locale = resources.configuration.locales[0]
            b.setContentText(resources.getQuantityString(R.plurals.progress_files, p.filesTotal, formatCount(p.filesDone, locale), formatCount(p.filesTotal, locale)))
        } else {
            b.setProgress(0, 0, true)
        }
        return b.build()
    }

    override fun onDestroy() {
        scope.cancel()
        wakeLock?.takeIf { it.isHeld }?.release()
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "stop"
        private const val PROGRESS_INTERVAL_MS = 1_000L
    }
}
