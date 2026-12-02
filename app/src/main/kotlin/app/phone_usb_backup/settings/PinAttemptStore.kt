package app.phone_usb_backup.settings

import android.content.Context
import androidx.core.content.edit
import app.phone_usb_backup.core.settings.PinAttempts
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton

/** Wrong helper PINs and the wait they started, kept in a small preferences file so they survive a restart. */
@Singleton
class PrefsPinAttemptStore @Inject constructor(@ApplicationContext context: Context) : PinAttempts.Store {
    private val prefs = context.getSharedPreferences("pin_attempts", Context.MODE_PRIVATE)

    override fun load(): Pair<Int, Long>? =
        if (prefs.contains(FAILS)) prefs.getInt(FAILS, 0) to prefs.getLong(UNTIL, 0L) else null

    override fun save(fails: Int, until: Long) {
        prefs.edit { putInt(FAILS, fails).putLong(UNTIL, until) }
    }

    private companion object {
        const val FAILS = "fails"
        const val UNTIL = "until"
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class PinAttemptStoreModule {
    @Binds
    abstract fun store(store: PrefsPinAttemptStore): PinAttempts.Store
}
