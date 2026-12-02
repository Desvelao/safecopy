package app.phone_usb_backup.data

import app.phone_usb_backup.core.Clock
import app.phone_usb_backup.core.settings.Settings
import app.phone_usb_backup.core.settings.SettingsCodec
import app.phone_usb_backup.core.settings.SettingsGuard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The settings, stored in Room. Every change is also kept as a snapshot, so "Restore last working settings"
 * can bring back the settings of the last successful backup.
 */
@Singleton
class SettingsRepository @Inject constructor(
    private val dao: SettingsDao,
    private val clock: Clock,
    scope: CoroutineScope,
) {
    private val mutex = Mutex()

    /** Null until loaded from the database. */
    val settings: StateFlow<Settings?> = dao.observe().map { SettingsCodec.decode(it?.encoded) }
        .stateIn(scope, SharingStarted.Eagerly, null)

    suspend fun current(): Settings = SettingsCodec.decode(dao.get()?.encoded)

    /**
     * Applies [change]. Risky changes are refused (returns false) while protection is on and the helper has
     * not unlocked the settings.
     */
    suspend fun update(unlocked: Boolean, change: (Settings) -> Settings): Boolean = mutex.withLock {
        val old = current()
        val new = change(old)
        if (new == old) return true
        if (!SettingsGuard.allowed(old, new, unlocked)) return false
        save(new)
        true
    }

    private suspend fun save(s: Settings) {
        val encoded = SettingsCodec.encode(s)
        dao.put(SettingsEntity(encoded = encoded))
        dao.snapshot(SnapshotEntity(createdAt = clock.now(), encoded = encoded))
        dao.trimSnapshots()
    }

    /**
     * Called after a successful backup with the settings it [used]: those are known to work. Not the current
     * settings, which may have been changed while the backup ran.
     */
    suspend fun markWorking(used: Settings) = mutex.withLock {
        val encoded = SettingsCodec.encode(used)
        val latest = dao.latestSnapshot()
        if (latest != null && latest.encoded == encoded) dao.markWorked(latest.id, clock.now())
        else dao.snapshot(SnapshotEntity(createdAt = clock.now(), encoded = encoded, workedAt = clock.now()))
    }

    /** Brings back the backup settings of the last successful run; the PIN and personal choices stay. */
    suspend fun restoreLastWorking(): Boolean = mutex.withLock {
        val snap = dao.lastWorking() ?: return false
        val old = SettingsCodec.decode(snap.encoded)
        val cur = current()
        save(
            cur.copy(
                driveUri = old.driveUri, driveId = old.driveId, driveLabel = old.driveLabel, folders = old.folders,
                drive2Uri = old.drive2Uri, drive2Id = old.drive2Id, drive2Label = old.drive2Label, swapWeeks = old.swapWeeks,
                excludes = old.excludes, reminderEnabled = old.reminderEnabled, reminderWeeks = old.reminderWeeks,
            ),
        )
        true
    }

    /** Full app reset (for a forgotten helper PIN): settings go back to first-run defaults; history stays. */
    suspend fun reset() = mutex.withLock { save(Settings()) }
}
