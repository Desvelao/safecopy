package app.phone_usb_backup.data

import android.content.Context
import androidx.room.Room
import app.phone_usb_backup.core.Clock
import app.phone_usb_backup.core.RandomSource
import app.phone_usb_backup.core.settings.PinHasher
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.time.ZoneId
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, "app.db").addMigrations(*AppDatabase.MIGRATIONS).build()

    @Provides
    fun runDao(db: AppDatabase): RunDao = db.runs()

    @Provides
    fun settingsDao(db: AppDatabase): SettingsDao = db.settings()

    @Provides
    @Singleton
    fun clock(): Clock = Clock.SYSTEM

    /** Not a singleton: each use (through `Provider<ZoneId>` in long-lived objects) gets the current zone. */
    @Provides
    fun zone(): ZoneId = ZoneId.systemDefault()

    @Provides
    @Singleton
    fun random(): RandomSource = RandomSource.SECURE

    @Provides
    @Singleton
    fun pinHasher(random: RandomSource): PinHasher = PinHasher(random)

    /** Lives as long as the app process; used for work that must outlive a screen. */
    @Provides
    @Singleton
    fun appScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
}
