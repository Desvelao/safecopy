package app.phone_usb_backup.ui.drives

import app.phone_usb_backup.ui.settings.ActionDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.phone_usb_backup.R
import app.phone_usb_backup.backup.BackupController
import app.phone_usb_backup.core.DriveCheck
import app.phone_usb_backup.core.DriveIndex
import app.phone_usb_backup.data.RunDao
import app.phone_usb_backup.data.SettingsRepository
import app.phone_usb_backup.ui.BackLink
import app.phone_usb_backup.ui.CalmCard
import app.phone_usb_backup.ui.CalmScreen
import app.phone_usb_backup.ui.CardDivider
import app.phone_usb_backup.ui.OutlinePill
import app.phone_usb_backup.ui.ScreenTitle
import app.phone_usb_backup.ui.SectionLabel
import app.phone_usb_backup.ui.ValueRow
import app.phone_usb_backup.ui.settings.ChoiceDialog
import app.phone_usb_backup.ui.settings.ConfirmDialog
import app.phone_usb_backup.ui.settings.HelperBanner
import app.phone_usb_backup.ui.settings.SettingsViewModel
import app.phone_usb_backup.ui.settings.UnlockDialog
import app.phone_usb_backup.ui.settings.messageRes
import app.phone_usb_backup.ui.settings.rememberDrivePicker
import app.phone_usb_backup.ui.settings.toast
import app.phone_usb_backup.ui.theme.LocalCalm
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** What the drives screen shows about the plugged-in drive: whether it is ready, and how many files are on it. */
@HiltViewModel
class DrivesViewModel @Inject constructor(
    runs: RunDao,
    private val settings: SettingsRepository,
    private val controller: BackupController,
) : ViewModel() {
    private val _filesOnDrive = MutableStateFlow<Int?>(null)
    val filesOnDrive: StateFlow<Int?> = _filesOnDrive

    /** Whether the plugged-in drive is the backup drive (OK: "Check my backup" can run); null until known. */
    private val _driveCheck = MutableStateFlow<DriveCheck?>(null)
    val driveCheck: StateFlow<DriveCheck?> = _driveCheck

    /** The list of files on the drive is still being read ([filesOnDrive] is null meanwhile, or when it could not be). */
    private val _reading = MutableStateFlow(true)
    val reading: StateFlow<Boolean> = _reading

    /** At least one backup worked, so there is something to check once the drive is plugged in. */
    val hasBackup: StateFlow<Boolean> = runs.all()
        .map { list -> list.any { !it.isCheck && it.runResult.isGood } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun refresh() {
        viewModelScope.launch {
            val s = settings.current()
            _reading.value = true
            _driveCheck.value = runCatching { controller.driveStatus(s).check }.getOrDefault(DriveCheck.MISSING)
            _filesOnDrive.value = withContext(Dispatchers.IO) {
                runCatching {
                    val drive = controller.drive(s)?.takeIf { it.isAvailable() } ?: return@runCatching null
                    DriveIndex.parse(drive.readText(controller.layout(s).indexPath)).size
                }.getOrNull()
            }
            _reading.value = false
        }
    }

    /** Starts the check; false when a run is already going. */
    fun check(): Boolean {
        if (controller.isBusy) return false
        controller.requestCheck()
        return true
    }
}

private enum class Dialog { UNLOCK, RESET, SECOND_DRIVE, SWAP }

/** What to open once the helper has typed the PIN (an enum, not a lambda, so it survives turning the phone). */
private enum class AfterUnlock { DRIVE, DRIVE2, SWAP }

/** The backup drives (A, and B for rotation), the files on the drive, and checking the backup. */
@Composable
fun DrivesScreen(
    onBack: () -> Unit,
    onBrowse: () -> Unit,
    onCheckStarted: () -> Unit,
    viewModel: DrivesViewModel = hiltViewModel(),
    settingsModel: SettingsViewModel = hiltViewModel(),
) {
    val settings by settingsModel.settings.collectAsStateWithLifecycle()
    val unlocked by settingsModel.unlocked.collectAsStateWithLifecycle()
    val onDrive by viewModel.filesOnDrive.collectAsStateWithLifecycle()
    val driveCheck by viewModel.driveCheck.collectAsStateWithLifecycle()
    val reading by viewModel.reading.collectAsStateWithLifecycle()
    val hasBackup by viewModel.hasBackup.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }
    val s = settings ?: return
    val c = LocalCalm.current
    val context = LocalContext.current
    var dialog by rememberSaveable { mutableStateOf<Dialog?>(null) }
    var afterUnlock by rememberSaveable { mutableStateOf<AfterUnlock?>(null) }
    val open = !s.protected || unlocked
    val pickDrive = rememberDrivePicker { settingsModel.registerDrive(it, slot = 1) }
    val pickDrive2 = rememberDrivePicker { settingsModel.registerDrive(it, slot = 2) }

    fun run(action: AfterUnlock) = when (action) {
        AfterUnlock.DRIVE -> pickDrive()
        AfterUnlock.DRIVE2 -> if (s.drive2Id == null) pickDrive2() else dialog = Dialog.SECOND_DRIVE
        AfterUnlock.SWAP -> dialog = Dialog.SWAP
    }

    fun guarded(action: AfterUnlock) {
        if (open) run(action) else {
            afterUnlock = action
            dialog = Dialog.UNLOCK
        }
    }

    LaunchedEffect(Unit) {
        settingsModel.messages.collect { m ->
            context.toast(m.messageRes())
            viewModel.refresh()
        }
    }

    CalmScreen(gap = 14.dp) {
        BackLink(onBack)
        if (s.protected && unlocked) HelperBanner(settingsModel::remainingMs)
        ScreenTitle(
            stringResource(R.string.settings_section_drives),
            onDrive?.let { pluralStringResource(R.plurals.history_on_drive, it, it) },
        )

        SectionLabel(stringResource(R.string.drives_section_mine))
        CalmCard(outlined = true) {
            ValueRow(
                stringResource(if (s.rotating) R.string.drive_name_a else R.string.settings_drive),
                s.driveLabel ?: stringResource(R.string.settings_drive_none), { guarded(AfterUnlock.DRIVE) }, locked = !open,
            )
            CardDivider()
            // Drive rotation: a second drive, used in turn, so one copy can be kept away from home.
            if (s.drive2Id != null) {
                ValueRow(stringResource(R.string.drive_name_b), s.drive2Label ?: stringResource(R.string.drive_name_b), { guarded(AfterUnlock.DRIVE2) }, locked = !open)
            } else {
                ValueRow(
                    stringResource(R.string.settings_drive2), stringResource(R.string.settings_drive2_none),
                    { guarded(AfterUnlock.DRIVE2) }, locked = !open, subtitle = stringResource(R.string.settings_drive2_note),
                )
            }
            if (s.rotating) {
                CardDivider()
                ValueRow(stringResource(R.string.settings_swap), pluralStringResource(R.plurals.swap_weeks, s.swapWeeks, s.swapWeeks), { guarded(AfterUnlock.SWAP) }, locked = !open)
            }
        }

        SectionLabel(stringResource(R.string.drives_section_files))
        val note = @Composable { res: Int -> Text(stringResource(res), style = MaterialTheme.typography.bodyMedium, color = c.textSecondary) }
        // What the plugged-in drive is decides the message first: "plug in your drive" only when it is not there.
        when {
            driveCheck == DriveCheck.OK && (onDrive ?: 0) > 0 -> {
                OutlinePill(stringResource(R.string.browse_button), onBrowse)
                // The progress and the result are shown on the main screen, like a backup's.
                OutlinePill(stringResource(R.string.check_button), { if (viewModel.check()) onCheckStarted() })
                Text(stringResource(R.string.check_button_note), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            }
            driveCheck == DriveCheck.OK && reading -> {} // a moment, while the list is read
            driveCheck == DriveCheck.OK && onDrive == 0 -> note(R.string.check_empty_text)
            driveCheck == DriveCheck.OK -> note(R.string.drives_unreadable)
            driveCheck == DriveCheck.NOT_YOURS -> note(R.string.browse_not_yours)
            driveCheck == null -> {}
            hasBackup -> note(R.string.browse_no_drive)
            else -> note(R.string.check_empty_text)
        }
    }

    when (dialog) {
        Dialog.UNLOCK -> UnlockDialog(
            check = settingsModel::unlock,
            onDone = { dialog = null; afterUnlock?.let(::run); afterUnlock = null },
            onDismiss = { dialog = null },
            onForgot = { dialog = Dialog.RESET },
        )
        Dialog.RESET -> ConfirmDialog(
            stringResource(R.string.reset_title), stringResource(R.string.reset_text), stringResource(R.string.reset_confirm),
            settingsModel::resetApp, { dialog = null },
        )
        Dialog.SECOND_DRIVE -> ActionDialog(
            stringResource(R.string.settings_drive2),
            listOf(stringResource(R.string.drive2_choose_other), stringResource(R.string.drive2_stop)),
            { if (it == 0) pickDrive2() else settingsModel.forgetSecondDrive() }, { dialog = null },
        )
        Dialog.SWAP -> {
            val weeks = listOf(1, 2, 4)
            ChoiceDialog(
                stringResource(R.string.settings_swap), weeks.map { pluralStringResource(R.plurals.swap_weeks, it, it) },
                weeks.indexOf(s.swapWeeks), { settingsModel.setSwapWeeks(weeks[it]) }, { dialog = null },
            )
        }
        null -> {}
    }
}
