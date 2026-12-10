package app.phone_usb_backup.backup

import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.BatteryManager
import android.provider.DocumentsContract
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import app.phone_usb_backup.R
import app.phone_usb_backup.core.BackupChecker
import app.phone_usb_backup.core.BackupEngine
import app.phone_usb_backup.core.BackupPlan
import app.phone_usb_backup.core.BackupPlanner
import app.phone_usb_backup.core.CheckSummary
import app.phone_usb_backup.core.Clock
import app.phone_usb_backup.core.ExportKind
import app.phone_usb_backup.core.ExportOutcome
import app.phone_usb_backup.core.ExportWriter
import app.phone_usb_backup.core.IndexEntry
import app.phone_usb_backup.core.fs.DriveLostException
import app.phone_usb_backup.core.DriveCheck
import app.phone_usb_backup.core.DriveIdentity
import app.phone_usb_backup.core.DriveIndex
import app.phone_usb_backup.core.DriveLayout
import app.phone_usb_backup.core.DriveMarker
import app.phone_usb_backup.core.ExcludeRules
import app.phone_usb_backup.core.Issue
import app.phone_usb_backup.core.Preflight
import app.phone_usb_backup.core.Problem
import app.phone_usb_backup.core.Problems
import app.phone_usb_backup.core.Progress
import app.phone_usb_backup.core.RandomSource
import app.phone_usb_backup.core.RunLog
import app.phone_usb_backup.core.RunOutcome
import app.phone_usb_backup.core.RunSummary
import app.phone_usb_backup.core.Severity
import app.phone_usb_backup.core.fs.SourceFile
import app.phone_usb_backup.core.RotationRule
import app.phone_usb_backup.core.settings.RegisteredDrive
import app.phone_usb_backup.core.settings.Settings
import app.phone_usb_backup.core.toLocalDate
import app.phone_usb_backup.crypto.Encryption
import app.phone_usb_backup.data.BackupRunEntity
import app.phone_usb_backup.data.RunDao
import app.phone_usb_backup.data.RunResult
import app.phone_usb_backup.data.SettingsRepository
import app.phone_usb_backup.storage.AllFilesSource
import app.phone_usb_backup.storage.DriveInfo
import app.phone_usb_backup.storage.PersonalData
import app.phone_usb_backup.storage.SafDrive
import app.phone_usb_backup.storage.hasFileAccess
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.cancellation.CancellationException
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

sealed interface RunState {
    data object Idle : RunState
    data object Preparing : RunState
    data class Blocked(val issues: List<Issue>) : RunState
    data class DriveProblem(val check: DriveCheck) : RunState
    data class Running(val progress: Progress) : RunState
    /** A backup ended; [summary] is null when it could not run. [problem] is set when the summary cannot tell it. */
    data class Finished(val summary: RunSummary?, val durationMs: Long, val warnings: List<Issue>, val problem: Problem? = null) : RunState

    /** A check of the whole backup ended; [summary] is null when it could not run. */
    data class Checked(val summary: CheckSummary?, val durationMs: Long, val problem: Problem? = null) : RunState
}

/**
 * What the home screen knows about the drive. With drive rotation, [slot] (1 = drive A, 2 = drive B) and [driveId]
 * say which registered drive is plugged in.
 */
data class DriveStatus(
    val check: DriveCheck,
    val freeBytes: Long? = null,
    val label: String? = null,
    val slot: Int? = null,
    val driveId: String? = null,
)

/** How registering a picked folder as a backup drive went. */
enum class RegisterResult { SAVED, FAILED, SAME_DRIVE }

/** Runs backups (inside [BackupService]) and answers drive questions for the screens. */
@Singleton
class BackupController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsRepo: SettingsRepository,
    private val runs: RunDao,
    private val source: AllFilesSource,
    private val driveInfo: DriveInfo,
    private val clock: Clock,
    private val zoneProvider: Provider<ZoneId>,
    private val random: RandomSource,
    private val personal: PersonalData,
    private val encryption: Encryption,
    private val speaker: DoneSpeaker,
    private val scope: CoroutineScope,
) {
    /** Read on each use: the phone's time zone can change while the app keeps running (travel). */
    private val zone: ZoneId get() = zoneProvider.get()

    private val _state = MutableStateFlow<RunState>(RunState.Idle)
    val state: StateFlow<RunState> = _state
    private val cancel = AtomicBoolean(false)

    /** Android's daily limit for long copies stopped the run (see [stopForTimeLimit]). */
    private val timeLimit = AtomicBoolean(false)

    /** The current (or last) run is a check of the whole backup rather than a backup. */
    @Volatile
    var checking: Boolean = false
        private set

    // A run row still RUNNING when the process starts belongs to a run that was killed (phone restart, crash).
    private val startup = scope.launch(Dispatchers.IO) { runs.markInterrupted() }

    val isBusy: Boolean get() = _state.value is RunState.Preparing || _state.value is RunState.Running

    fun requestStart() = request(check = false)

    /** Reads the whole backup back from the drive: "Check my backup". */
    fun requestCheck() = request(check = true)

    private fun request(check: Boolean) {
        if (isBusy) return
        checking = check
        cancel.set(false)
        timeLimit.set(false)
        _state.value = RunState.Preparing
        // Old messages no longer apply: the last result is replaced, and a backup answers "Time to back up" and
        // "Back up now?" (a check does not, so those stay).
        NotificationManagerCompat.from(context).apply {
            cancel(Notifications.ID_RESULT)
            if (!check) {
                cancel(Notifications.ID_REMINDER)
                cancel(Notifications.ID_DRIVE)
            }
        }
        try {
            ContextCompat.startForegroundService(context, Intent(context, BackupService::class.java))
        } catch (_: RuntimeException) {
            // Android refused (e.g. ForegroundServiceStartNotAllowedException: started from the background, or the
            // daily time for long copies is used up). Never leave the big button stuck on "Getting ready".
            startFailed()
        }
    }

    /** The backup service could not start: say so instead of waiting forever. */
    fun startFailed() {
        if (_state.value !is RunState.Preparing) return
        _state.value = if (checking) RunState.Checked(null, 0, Problem.START_REFUSED) else RunState.Finished(null, 0, emptyList(), Problem.START_REFUSED)
        scope.launch { announceEnd() }
    }

    fun cancel() = cancel.set(true)

    /** Android's daily time for long copies is used up: stop the safe way, and say why it stopped. */
    fun stopForTimeLimit() {
        timeLimit.set(true)
        cancel.set(true)
    }

    /** Back to the main screen after the done screen or a problem card. */
    fun acknowledge() {
        if (!isBusy) _state.value = RunState.Idle
    }

    /** The registered drive found plugged in by the last [driveStatus] (drive rotation); drive A until then. */
    @Volatile
    private var activeSlot: Int = 1

    /** The drive the app works with: the one plugged in, as [driveStatus] found it. */
    fun activeDrive(settings: Settings): RegisteredDrive? =
        settings.drives.firstOrNull { it.slot == activeSlot } ?: settings.drives.firstOrNull()

    private fun activeUri(settings: Settings): Uri? = (activeDrive(settings)?.uri ?: settings.driveUri)?.let(Uri::parse)

    /** The layout for the picked folder: see [DriveLayout.baseFor]. */
    fun layout(settings: Settings): DriveLayout = DriveLayout(settings.phoneName, base(activeUri(settings)), encrypted = settings.encrypt, sortPhotos = settings.sortPhotosByDate)

    private fun base(uri: Uri?): String =
        DriveLayout.baseFor(uri?.let { runCatching { DocumentsContract.getTreeDocumentId(it).substringAfter(':', "") }.getOrNull() }.orEmpty())

    fun drive(settings: Settings): SafDrive? {
        val uri = activeUri(settings) ?: return null
        return SafDrive(context.contentResolver, uri) { driveInfo.freeBytes(uri) }
    }

    /**
     * Which registered drive is plugged in, if any. With two drives each is probed; when both are there (two folders
     * on one drive, while testing) the one whose last good backup is oldest is used, so they still take turns.
     */
    suspend fun driveStatus(settings: Settings): DriveStatus = withContext(Dispatchers.IO) {
        // A picked folder without an id yet (never happens after setup) is still probed, as a new drive.
        val trees = settings.drives.ifEmpty { listOfNotNull(settings.driveUri?.let { RegisteredDrive(1, it, "", settings.driveLabel) }) }
        if (trees.isEmpty()) return@withContext DriveStatus(DriveCheck.MISSING)
        val ids = settings.drives.map { it.id }
        val matched = ArrayList<RegisteredDrive>()
        var other: DriveCheck? = null
        for (t in trees) {
            val uri = t.uri.toUri()
            val drive = SafDrive(context.contentResolver, uri) { driveInfo.freeBytes(uri) }
            if (!drive.isAvailable()) continue
            val marker = runCatching { DriveMarker.parse(drive.readText(DriveLayout("", base(uri)).markerPath)) }.getOrNull()
            val check = DriveIdentity.check(true, marker, ids)
            if (check == DriveCheck.OK && marker?.id == t.id) matched += t else if (other == null) other = check
        }
        val found = if (matched.size < 2) matched.firstOrNull() else {
            val last = lastGoodByDrive(settings)
            val id = RotationRule.oldest(matched.associate { it.id to last[it.id] })
            matched.firstOrNull { it.id == id } ?: matched.first()
        }
        if (found != null) {
            activeSlot = found.slot
            val uri = found.uri.toUri()
            return@withContext DriveStatus(DriveCheck.OK, driveInfo.freeBytes(uri), driveInfo.label(uri), found.slot, found.id)
        }
        other?.let { return@withContext DriveStatus(it) }
        val elsewhere = driveInfo.otherRemovableDrivePresent(trees.map { it.uri.toUri() })
        DriveStatus(if (elsewhere) DriveCheck.NOT_YOURS else DriveCheck.MISSING)
    }

    /** The day of the last good backup on each registered drive (null: never). Runs from before rotation used drive A. */
    suspend fun lastGoodByDrive(settings: Settings): Map<String, java.time.LocalDate?> {
        val good = runs.goodBackups()
        return settings.drives.associate { d ->
            d.id to good.firstOrNull { (it.driveId ?: settings.driveId) == d.id }?.startedAt?.toLocalDate(zone)
        }
    }

    /**
     * Registers the folder the person picked as the backup drive. A drive that already has a marker (for
     * example after reinstalling the app) keeps its id, so its backups continue.
     */
    suspend fun registerDrive(uri: Uri, unlocked: Boolean, slot: Int = 1): RegisterResult = withContext(Dispatchers.IO) {
        val drive = SafDrive(context.contentResolver, uri) { driveInfo.freeBytes(uri) }
        val markerPath = DriveLayout("", base(uri)).markerPath
        val phoneName = settingsRepo.current().phoneName
        val marker = DriveMarker.readOrCreate(drive, markerPath) {
            DriveMarker(DriveMarker.newId(random), phoneName, clock.now().toLocalDate(zone).toString())
        }
        val current = settingsRepo.current()
        // The same drive twice would not be a second copy: refuse it.
        val otherId = if (slot == 1) current.drive2Id else current.driveId
        if (marker.id == otherId) return@withContext RegisterResult.SAME_DRIVE
        val label = driveInfo.label(uri)
        val ok = settingsRepo.update(unlocked) {
            if (slot == 1) it.copy(driveUri = uri.toString(), driveId = marker.id, driveLabel = label)
            else it.copy(drive2Uri = uri.toString(), drive2Id = marker.id, drive2Label = label)
        }
        if (ok) RegisterResult.SAVED else RegisterResult.FAILED
    }

    /** Stops using drive B: backups go to drive A only. Nothing on either drive changes. */
    suspend fun forgetSecondDrive(unlocked: Boolean): Boolean =
        settingsRepo.update(unlocked) { it.copy(drive2Uri = null, drive2Id = null, drive2Label = null) }

    /** The phone files in the backup's folders, as a backup would see them ("Free up space" lists from these). */
    fun phoneFiles(settings: Settings): List<SourceFile> = scan(settings)

    /** The files to back up; folders that could not be read are added to [unreadable]. */
    private fun scan(settings: Settings, unreadable: MutableList<String>? = null): List<SourceFile> {
        val rules = ExcludeRules(settings.excludes)
        val files = ArrayList<SourceFile>()
        val seen = HashSet<String>()
        for (folder in settings.folders) {
            source.walk(folder, rules::excludesPath, { unreadable?.add(it) }) { f ->
                if (!rules.excludesPath(f.path) && seen.add(f.path)) files += f
            }
        }
        return files
    }

    /** A quick plan for the "About 4 minutes · 86 new files" line. Null when the drive is not ready. */
    suspend fun preview(settings: Settings): BackupPlan? = withContext(Dispatchers.IO) {
        val drive = drive(settings) ?: return@withContext null
        if (!drive.isAvailable()) return@withContext null
        val uri = activeUri(settings)!!
        runCatching {
            val layout = layout(settings)
            val index = DriveIndex.parse(drive.readText(layout.indexPath))
            BackupPlanner.plan(scan(settings), index, Preflight.maxFileSize(driveInfo.fileSystem(uri), settings.encrypt))
        }.getOrNull()
    }

    /** The requested run: a backup or a check. Called by [BackupService]. */
    suspend fun execute() {
        if (checking) executeCheck() else executeBackup()
        announceEnd()
    }

    /** The sound (only when it worked) and the spoken result (whatever happened), as the settings ask. */
    private suspend fun announceEnd() {
        val settings = settingsRepo.current()
        val state = _state.value
        val worked = (state is RunState.Finished && state.summary?.outcome == RunOutcome.DONE && state.problem == null) ||
            (state is RunState.Checked && state.summary?.outcome == RunOutcome.DONE)
        if (settings.soundWhenDone && worked) playDoneSound()
        if (settings.speakWhenDone) resultMessage(context, state)?.let { (title, text) -> speaker.speak("$title. $text") }
    }

    /** The whole backup run, on a background thread. */
    private suspend fun executeBackup() = withContext(Dispatchers.IO) {
        startup.join()
        val started = clock.now()
        val settings = settingsRepo.current()
        val status = driveStatus(settings)
        if (status.check != DriveCheck.OK) {
            _state.value = RunState.DriveProblem(status.check)
            return@withContext
        }
        if (!hasFileAccess(context)) {
            // Without it every folder looks empty or unreadable: say what to do instead of copying nothing.
            _state.value = RunState.Finished(null, 0, emptyList(), Problem.NO_FILE_ACCESS)
            return@withContext
        }
        if (encryption.keyNeeded(settings)) {
            // Copies could be made, but not read back and checked: ask for the backup password first.
            _state.value = RunState.Finished(null, 0, emptyList(), Problem.KEY_NEEDED)
            return@withContext
        }
        val drive = drive(settings)!!
        val uri = activeUri(settings)!!
        val layout = layout(settings)
        val plan: BackupPlan
        val warnings: List<Issue>
        var runId: Long? = null
        var log: RunLog? = null
        try {
            val index = DriveIndex.parse(drive.readText(layout.indexPath))
            val unreadable = ArrayList<String>()
            plan = BackupPlanner.plan(scan(settings, unreadable), index, Preflight.maxFileSize(driveInfo.fileSystem(uri), settings.encrypt))
            val battery = context.getSystemService(BatteryManager::class.java)
            val engine = BackupEngine(source, drive, layout, clock, zone, encryption.codec(settings), encryption.reader(drive))
            // Unfinished copies of a stopped run are written again from the start: their room counts as free.
            val reusable = runCatching { engine.reusableBytes(plan, index) }.getOrDefault(0L)
            val issues = Preflight.check(
                plan, driveInfo.freeBytes(uri)?.let { it + reusable },
                battery?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 },
                battery?.isCharging ?: false,
            )
            if (issues.any { it.severity == Severity.BLOCK }) {
                _state.value = RunState.Blocked(issues)
                return@withContext
            }
            warnings = issues
            val id = runs.insert(BackupRunEntity(startedAt = started, alreadyOnDrive = plan.alreadyOnDrive, driveId = status.driveId))
            runId = id
            drive.mkdirs(layout.logsDir)
            // The password-locked key and the "how to open" note go on every drive that gets encrypted copies.
            if (settings.encrypt) encryption.ensureOnDrive(drive, layout, settings, context.getString(R.string.encrypted_readme))
            val runLog = RunLog(drive, "${layout.logsDir}/${RunLog.fileName(started, zone)}", clock, zone)
            log = runLog
            _state.value = RunState.Running(Progress(plan.filesToCopy, plan.bytesToCopy, 0, 0, plan.alreadyOnDrive, null, null))
            unreadable.forEach { runLog.line("Could not read the folder $it: its files were not backed up") }
            // Unreadable folders count as problems, so the run is not reported as complete.
            val summary = engine.run(plan, index, runLog, isCancelled = { cancel.get() }, verify = settings.verifyCopies) { _state.value = RunState.Running(it) }
                .let { if (unreadable.isEmpty()) it else it.copy(failed = unreadable + it.failed, unreadableFolders = unreadable.size) }
                .let { if (it.outcome == RunOutcome.DONE) saveExports(settings, drive, layout, index, runLog, it) else it }
            val result = when (summary.outcome) {
                RunOutcome.CANCELLED -> RunResult.STOPPED
                RunOutcome.DRIVE_LOST -> RunResult.DRIVE_LOST
                RunOutcome.DRIVE_FULL -> RunResult.DRIVE_FULL
                RunOutcome.DONE -> if (summary.failed.isEmpty() && summary.skippedTooLarge == 0) RunResult.OK else RunResult.PARTIAL
            }
            runs.update(
                BackupRunEntity(
                    id = id, startedAt = started, endedAt = clock.now(), filesCopied = summary.copied,
                    bytesCopied = summary.copiedBytes, alreadyOnDrive = summary.alreadyOnDrive,
                    problems = summary.failed.size, tooLarge = summary.skippedTooLarge, result = result.name,
                    verified = summary.verified, driveId = status.driveId,
                ),
            )
            if (result == RunResult.OK || result == RunResult.PARTIAL) settingsRepo.markWorking(settings)
            val stoppedBy = if (summary.outcome == RunOutcome.CANCELLED && timeLimit.get()) Problem.TIME_LIMIT else null
            _state.value = RunState.Finished(summary, clock.now() - started, warnings, stoppedBy)
        } catch (e: CancellationException) {
            // The service was destroyed mid-run. Record it (the next backup continues from here) and pass it on.
            withContext(NonCancellable) { runId?.let { endRun(it, started, RunResult.INTERRUPTED) } }
            _state.value = RunState.Finished(null, clock.now() - started, emptyList(), Problem.INTERRUPTED)
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Backup failed", e)
            runCatching {
                log?.line("Stopped by an error: ${e.message ?: e.javaClass.simpleName}")
                log?.flush()
            }
            runCatching { endRun(runId, started, RunResult.FAILED) }
            val problem = Problems.classify(e, runCatching { driveInfo.freeBytes(uri) }.getOrNull())
            _state.value = RunState.Finished(null, clock.now() - started, emptyList(), problem)
        }
    }

    /**
     * Reads every file the index points at and compares it with its checksum (see [BackupChecker]). Like a backup,
     * it runs in [BackupService], checks the drive's identity first and keeps a log in `logs/`.
     */
    private suspend fun executeCheck() = withContext(Dispatchers.IO) {
        startup.join()
        val started = clock.now()
        val settings = settingsRepo.current()
        val status = driveStatus(settings)
        if (status.check != DriveCheck.OK) {
            _state.value = RunState.DriveProblem(status.check)
            return@withContext
        }
        if (encryption.keyNeeded(settings)) {
            _state.value = RunState.Checked(null, 0, Problem.KEY_NEEDED)
            return@withContext
        }
        val drive = drive(settings)!!
        val layout = layout(settings)
        var runId: Long? = null
        var log: RunLog? = null
        try {
            val indexText = drive.readText(layout.indexPath)
            // The phone's files, to check copies made before checksums were kept.
            val phone = scan(settings).associateBy { it.path }
            val id = runs.insert(BackupRunEntity(startedAt = started, kind = BackupRunEntity.KIND_CHECK, driveId = status.driveId))
            runId = id
            drive.mkdirs(layout.logsDir)
            val runLog = RunLog(drive, "${layout.logsDir}/${RunLog.fileName(started, zone, "check")}", clock, zone)
            log = runLog
            _state.value = RunState.Running(Progress(0, 0, 0, 0, 0, null, null))
            val summary = BackupChecker(source, drive, layout, clock, encryption.reader(drive))
                .check(indexText, phone, runLog, isCancelled = { cancel.get() }) { _state.value = RunState.Running(it) }
            val result = when (summary.outcome) {
                RunOutcome.CANCELLED -> RunResult.STOPPED
                RunOutcome.DRIVE_LOST -> RunResult.DRIVE_LOST
                RunOutcome.DRIVE_FULL -> RunResult.FAILED // a check writes nothing but its log
                RunOutcome.DONE -> if (summary.allSafe) RunResult.OK else RunResult.PARTIAL
            }
            runs.update(
                BackupRunEntity(
                    id = id, startedAt = started, endedAt = clock.now(), result = result.name, kind = BackupRunEntity.KIND_CHECK,
                    verified = summary.safe, damaged = summary.damaged.size + summary.unreadable.size, driveId = status.driveId,
                ),
            )
            val stoppedBy = if (summary.outcome == RunOutcome.CANCELLED && timeLimit.get()) Problem.TIME_LIMIT else null
            _state.value = RunState.Checked(summary, clock.now() - started, stoppedBy)
        } catch (e: CancellationException) {
            withContext(NonCancellable) { runId?.let { endRun(it, started, RunResult.INTERRUPTED) } }
            _state.value = RunState.Checked(null, clock.now() - started, Problem.INTERRUPTED)
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Check failed", e)
            runCatching {
                log?.line("Stopped by an error: ${e.message ?: e.javaClass.simpleName}")
                log?.flush()
            }
            runCatching { endRun(runId, started, RunResult.FAILED, BackupRunEntity.KIND_CHECK) }
            // Name the reason as a backup does, so the result says what happened and offers the right help.
            val problem = if (e is DriveLostException) Problem.DRIVE_LOST
            else Problems.classify(e, runCatching { drive(settings)?.freeBytes() }.getOrNull())
            _state.value = RunState.Checked(null, clock.now() - started, problem)
        }
    }

    /**
     * After the files: the contacts and the calendar, when they are switched on. One that cannot be saved (no
     * permission any more, drive error) counts as a problem, so the run is not reported as complete.
     */
    private fun saveExports(
        settings: Settings, drive: SafDrive, layout: DriveLayout, index: MutableMap<String, IndexEntry>, log: RunLog, summary: RunSummary,
    ): RunSummary {
        val kinds = ExportKind.entries.filter { if (it == ExportKind.CONTACTS) settings.saveContacts else settings.saveCalendar }
        if (kinds.isEmpty()) return summary
        val writer = ExportWriter(drive, layout, clock, zone, encryption.codec(settings), encryption.reader(drive))
        val outcomes = LinkedHashMap<ExportKind, ExportOutcome>()
        var outcome = summary.outcome
        for (kind in kinds) {
            outcomes[kind] = try {
                val bytes = personal.read(kind)
                when {
                    bytes == null -> ExportOutcome.Failed(ExportOutcome.NO_PERMISSION).also { log.line("Could not save ${kind.folder.lowercase()}: the app may not read them any more") }
                    bytes.isEmpty() -> ExportOutcome.Unchanged.also { log.line("${kind.folder}: nothing to save on the phone") }
                    else -> writer.write(kind, bytes, index, settings.verifyCopies, log)
                }
            } catch (_: DriveLostException) {
                outcome = RunOutcome.DRIVE_LOST
                log.line("Stopped: the drive was disconnected.")
                break
            } catch (e: Exception) {
                Log.w(TAG, "Could not save ${kind.folder}", e)
                log.line("Could not save ${kind.folder.lowercase()}: ${e.message ?: e.javaClass.simpleName}")
                ExportOutcome.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
        log.flush()
        val failed = outcomes.filterValues { it is ExportOutcome.Failed }.keys.map { it.folder }
        return summary.copy(outcome = outcome, exports = outcomes, failed = summary.failed + failed)
    }

    /** Closes this run's history row (or adds one when the run failed before it had a row). */
    private suspend fun endRun(runId: Long?, started: Long, result: RunResult, kind: String = BackupRunEntity.KIND_BACKUP) {
        val row = runId?.let { runs.get(it) }
        if (row != null) runs.update(row.copy(endedAt = clock.now(), result = result.name))
        else runs.insert(BackupRunEntity(startedAt = started, endedAt = clock.now(), result = result.name, kind = kind))
    }

    private companion object {
        const val TAG = "BackupController"
    }

    private fun playDoneSound() {
        runCatching { RingtoneManager.getRingtone(context, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))?.play() }
    }
}
