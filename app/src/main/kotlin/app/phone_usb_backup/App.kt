package app.phone_usb_backup

import android.app.Application
import android.content.Context
import app.phone_usb_backup.backup.Notifications
import app.phone_usb_backup.core.Clock
import app.phone_usb_backup.data.SettingsRepository
import app.phone_usb_backup.reminder.ReminderWorker
import app.phone_usb_backup.settings.AppLanguage
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Provider

@HiltAndroidApp
class App : Application() {
    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var scope: CoroutineScope
    @Inject lateinit var clock: Clock
    @Inject lateinit var zone: Provider<ZoneId>

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(AppLanguage.wrap(base))
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        AppLanguage.reapply(this) // before Android 13: keep the chosen language after a rotation or theme change
    }

    override fun onCreate() {
        super.onCreate()
        Notifications.createChannels(this)
        // Keep the daily reminder check in step with the settings.
        scope.launch {
            settings.settings.filterNotNull().map { it.setupDone && it.reminderEnabled }.distinctUntilChanged().collect {
                ReminderWorker.schedule(this@App, it, clock.now(), zone.get())
            }
        }
    }
}
