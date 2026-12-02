package app.phone_usb_backup.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.phone_usb_backup.backup.BackupController
import app.phone_usb_backup.backup.DriveStatus
import app.phone_usb_backup.backup.RunState
import app.phone_usb_backup.core.BackupPlan
import app.phone_usb_backup.core.Clock
import app.phone_usb_backup.core.DriveCheck
import app.phone_usb_backup.core.Freshness
import app.phone_usb_backup.core.Light
import app.phone_usb_backup.core.RotationRule
import app.phone_usb_backup.core.settings.RegisteredDrive
import app.phone_usb_backup.core.settings.Settings
import app.phone_usb_backup.core.toLocalDate
import app.phone_usb_backup.data.BackupRunEntity
import app.phone_usb_backup.data.RunDao
import app.phone_usb_backup.core.RunHistory
import app.phone_usb_backup.data.SettingsRepository
import app.phone_usb_backup.settings.HelperSession
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.ZoneId
import javax.inject.Inject

data class HomeUi(
    val settings: Settings = Settings(),
    val drive: DriveStatus? = null,
    val plan: BackupPlan? = null,
    val checkingPlan: Boolean = false,
    val runs: List<BackupRunEntity> = emptyList(),
    val unlocked: Boolean = false,
    val zone: ZoneId = ZoneId.systemDefault(),
    val now: Long = 0,
) {
    /** Backups only: a check of the backup is listed in the history but is not a backup. */
    private val backups: List<BackupRunEntity> get() = runs.filter { !it.isCheck }
    val lastGood: BackupRunEntity? get() = backups.firstOrNull { it.runResult.isGood }
    val goodCount: Int get() = backups.count { it.runResult.isGood }
    val light: Light get() = Freshness.light(lastGood?.startedAt?.toLocalDate(zone), now.toLocalDate(zone), settings.reminderIntervalDays)
    val daysSince: Long? get() = lastGood?.let { Freshness.daysSince(it.startedAt.toLocalDate(zone), now.toLocalDate(zone)) }

    /** Runs from before drive rotation recorded no drive: they used drive A. */
    private fun driveOf(r: BackupRunEntity): String? = r.driveId ?: settings.driveId

    /** The last run on the drive plugged in stopped early, so the button says "Continue backup". */
    val canContinue: Boolean
        get() {
            val here = drive?.driveId
            val runs = if (settings.rotating && here != null) backups.filter { driveOf(it) == here } else backups
            return RunHistory.canContinue(runs.map { it.runResult })
        }

    /** With two drives: the one plugged in now, or else the one that got the last good backup. */
    val driveInUse: RegisteredDrive?
        get() {
            if (!settings.rotating) return null
            val id = drive?.driveId ?: lastGood?.let(::driveOf) ?: return null
            return settings.drives.firstOrNull { it.id == id }
        }

    /** With two drives: the drive to back up to next, when it is time to swap (see [RotationRule]). */
    val swapTo: RegisteredDrive?
        get() {
            val inUse = driveInUse ?: return null
            val good = backups.filter { it.runResult.isGood }
            val last = settings.drives.associate { d -> d.id to good.firstOrNull { driveOf(it) == d.id }?.startedAt?.toLocalDate(zone) }
            val id = RotationRule.swapDue(last, inUse.id, now.toLocalDate(zone), settings.swapWeeks) ?: return null
            return settings.drives.firstOrNull { it.id == id }
        }
}

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val controller: BackupController,
    private val settingsRepo: SettingsRepository,
    private val clock: Clock,
    private val encryption: app.phone_usb_backup.crypto.Encryption,
    runDao: RunDao,
    helper: HelperSession,
) : ViewModel() {
    private val drive = MutableStateFlow<DriveStatus?>(null)
    private val plan = MutableStateFlow<BackupPlan?>(null)
    private val checking = MutableStateFlow(false)

    /** The time the screen's "today / 3 days ago" and the freshness light are worked out from; moved on by [refresh]. */
    private val now = MutableStateFlow(clock.now())
    private val _prompt = MutableStateFlow(false)
    val prompt: StateFlow<Boolean> = _prompt
    val runState: StateFlow<RunState> = controller.state

    /** The run on screen is a check of the backup, not a backup. */
    val checkingBackup: Boolean get() = controller.checking

    val ui: StateFlow<HomeUi> = combine(
        combine(settingsRepo.settings.filterNotNull(), drive, plan, checking) { s, d, p, c -> arrayOf(s, d, p, c) },
        runDao.all(),
        helper.unlocked,
        now,
    ) { a, runs, unlocked, t ->
        HomeUi(a[0] as Settings, a[1] as DriveStatus?, a[2] as BackupPlan?, a[3] as Boolean, runs, unlocked, now = t)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUi(now = clock.now()))

    private var refreshJob: Job? = null

    /** Re-checks the drive and what would be copied. [fromMount] = a drive was just plugged in. */
    fun refresh(fromMount: Boolean = false) {
        // Reopened on another day with no drive plugged in, nothing else changes: the dates must still move on.
        now.value = clock.now()
        if (controller.isBusy) return
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            val settings = settingsRepo.settings.filterNotNull().first()
            if (!settings.setupDone) return@launch
            val before = drive.value?.check
            val status = controller.driveStatus(settings)
            drive.value = status
            // A "plug in your drive" message is out of date once the drive is back.
            val run = controller.state.value
            if (status.check == DriveCheck.OK && run is RunState.DriveProblem && run.check == DriveCheck.MISSING) controller.acknowledge()
            if (fromMount && before != DriveCheck.OK && status.check == DriveCheck.OK) _prompt.value = true
            if (status.check == DriveCheck.OK) {
                checking.value = true
                plan.value = controller.preview(settings)
                checking.value = false
            } else {
                plan.value = null
            }
        }
    }

    fun showPrompt() {
        if (!controller.isBusy) _prompt.value = true
    }

    fun dismissPrompt() {
        _prompt.value = false
    }

    fun start() {
        _prompt.value = false
        controller.requestStart()
    }

    /** The backup password, when this phone lost the encryption key (app data cleared). */
    suspend fun unlockKey(password: String): Boolean = encryption.unlock(password)

    /** "Check again" after a check of the backup could not finish. */
    fun checkAgain() = controller.requestCheck()

    fun stop() = controller.cancel()

    fun finish() {
        controller.acknowledge()
        refresh()
    }
}
