package app.phone_usb_backup.ui.history

import app.phone_usb_backup.ui.formatCount
import app.phone_usb_backup.ui.preview.PreviewVariants
import app.phone_usb_backup.ui.preview.PreviewVariant
import app.phone_usb_backup.ui.preview.PreviewFrame
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.phone_usb_backup.R
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.ui.platform.LocalConfiguration
import app.phone_usb_backup.backup.BackupController
import app.phone_usb_backup.core.DriveIndex
import app.phone_usb_backup.core.RunHistory
import app.phone_usb_backup.data.BackupRunEntity
import app.phone_usb_backup.data.RunDao
import app.phone_usb_backup.data.RunResult
import app.phone_usb_backup.data.SettingsRepository
import app.phone_usb_backup.ui.BackLink
import app.phone_usb_backup.ui.Badge
import app.phone_usb_backup.ui.CalmScreen
import app.phone_usb_backup.ui.ScreenTitle
import app.phone_usb_backup.ui.StatusBadge
import app.phone_usb_backup.ui.driveName
import app.phone_usb_backup.ui.duration
import app.phone_usb_backup.ui.friendlyDate
import app.phone_usb_backup.ui.size
import app.phone_usb_backup.ui.theme.LocalCalm
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@HiltViewModel
class HistoryViewModel @Inject constructor(
    runs: RunDao,
    private val settings: SettingsRepository,
    private val controller: BackupController,
) : ViewModel() {
    val runs: StateFlow<List<BackupRunEntity>> = runs.all().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val appSettings: StateFlow<app.phone_usb_backup.core.settings.Settings?> = settings.settings
    private val _filesOnDrive = MutableStateFlow<Int?>(null)
    val filesOnDrive: StateFlow<Int?> = _filesOnDrive

    fun refresh() {
        viewModelScope.launch {
            val s = settings.current()
            _filesOnDrive.value = withContext(Dispatchers.IO) {
                runCatching {
                    val drive = controller.drive(s)?.takeIf { it.isAvailable() } ?: return@runCatching null
                    DriveIndex.parse(drive.readText(controller.layout(s).indexPath)).size
                }.getOrNull()
            }
        }
    }
}

@Composable
fun HistoryScreen(onBack: () -> Unit, viewModel: HistoryViewModel = hiltViewModel()) {
    val runs by viewModel.runs.collectAsStateWithLifecycle()
    val onDrive by viewModel.filesOnDrive.collectAsStateWithLifecycle()
    val settings by viewModel.appSettings.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }
    val c = LocalCalm.current
    CalmScreen {
        BackLink(onBack)
        ScreenTitle(
            stringResource(R.string.history_title_long),
            onDrive?.let { pluralStringResource(R.plurals.history_on_drive, it, it) } ?: stringResource(R.string.history_subtitle_unknown),
        )
        if (runs.isEmpty()) {
            Text(stringResource(R.string.history_empty), style = MaterialTheme.typography.bodyLarge, color = c.textSecondary)
        }
        val shown = runs.filter { it.runResult != RunResult.RUNNING }
        // Runs from before drive rotation recorded no drive: they used drive A.
        val s = settings
        val driveOf = { r: BackupRunEntity -> r.driveId ?: s?.driveId }
        // "Finished later" is about backups on the same drive; checks of the backup sit between them without counting.
        val later = shown.filter { !it.isCheck }.groupBy(driveOf).values.flatMap { backups ->
            backups.zip(RunHistory.finishedLater(backups.map { it.runResult })).filter { it.second }.map { it.first.id }
        }.toHashSet()
        val context = androidx.compose.ui.platform.LocalContext.current
        shown.forEach { run ->
            val drive = if (s?.rotating == true) s.drives.firstOrNull { it.id == driveOf(run) }?.let { driveName(context, it) } else null
            RunCard(run, run.id in later, drive)
        }
    }
}

@Composable
private fun RunCard(run: BackupRunEntity, finishedLater: Boolean, drive: String? = null) {
    val c = LocalCalm.current
    val badge = when (run.runResult) {
        RunResult.OK -> Badge.DONE
        RunResult.FAILED, RunResult.DRIVE_FULL -> Badge.BAD
        else -> Badge.WARN
    }
    val seconds = ((run.endedAt ?: run.startedAt) - run.startedAt) / 1000
    val summary = pluralStringResource(R.plurals.new_files, run.filesCopied, run.filesCopied)
    val locale = LocalConfiguration.current.locales[0]
    val detail = if (run.isCheck) when (run.runResult) {
        RunResult.OK -> stringResource(R.string.history_row_check_ok, java.text.NumberFormat.getIntegerInstance(locale).format(run.verified))
        RunResult.PARTIAL -> stringResource(R.string.history_row_check_problems, run.damaged)
        RunResult.FAILED -> stringResource(R.string.history_row_check_failed)
        else -> stringResource(R.string.history_row_check_stopped)
    } else when (run.runResult) {
        RunResult.OK -> stringResource(R.string.history_row_ok, summary, duration(seconds))
        RunResult.PARTIAL -> (run.problems + run.tooLarge).let { n -> pluralStringResource(R.plurals.history_row_partial, n, summary, formatCount(n)) }
        RunResult.STOPPED -> stringResource(R.string.history_row_stopped, summary)
        RunResult.DRIVE_LOST -> stringResource(R.string.history_row_lost, summary)
        RunResult.DRIVE_FULL -> stringResource(R.string.history_row_full, summary)
        RunResult.INTERRUPTED -> stringResource(R.string.history_row_interrupted)
        RunResult.FAILED -> stringResource(R.string.history_row_failed)
        RunResult.RUNNING -> ""
    }.let { text -> if (finishedLater) text + " " + stringResource(R.string.history_finished_later) else text }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(c.card)
            .then(if (c.highContrast) Modifier.border(c.thinBorder, c.divider, RoundedCornerShape(18.dp)) else Modifier).padding(16.dp),
        verticalAlignment = if (badge == Badge.DONE) Alignment.CenterVertically else Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        StatusBadge(badge)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(friendlyDate(run.startedAt), style = MaterialTheme.typography.titleMedium)
            if (drive != null) Text(drive, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
            if (run.bytesCopied > 0 && run.runResult == RunResult.OK) {
                Text(size(run.bytesCopied), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            }
        }
    }
}

@Preview(widthDp = 380)
@Composable
private fun RunCardsPreview(@PreviewParameter(PreviewVariants::class) variant: PreviewVariant) = PreviewFrame(variant) {
    Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val day = 1_764_633_600_000L
        RunCard(BackupRunEntity(startedAt = day, endedAt = day + 254_000, filesCopied = 86, bytesCopied = 412L shl 20, result = RunResult.OK.name), false)
        RunCard(BackupRunEntity(startedAt = day - 3_600_000, endedAt = day, result = RunResult.OK.name, kind = BackupRunEntity.KIND_CHECK, verified = 1_240), false)
        RunCard(BackupRunEntity(startedAt = day - 86_400_000, filesCopied = 12, problems = 2, result = RunResult.PARTIAL.name), false)
        RunCard(BackupRunEntity(startedAt = day - 2 * 86_400_000, filesCopied = 40, result = RunResult.DRIVE_LOST.name), true)
        RunCard(BackupRunEntity(startedAt = day - 3 * 86_400_000, result = RunResult.FAILED.name), false)
    }
}

