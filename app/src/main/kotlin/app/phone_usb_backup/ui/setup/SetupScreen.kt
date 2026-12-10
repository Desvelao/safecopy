package app.phone_usb_backup.ui.setup

import app.phone_usb_backup.ui.BackLink
import androidx.activity.compose.BackHandler
import android.Manifest
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.phone_usb_backup.R
import app.phone_usb_backup.storage.LEGACY_STORAGE_PERMISSIONS
import app.phone_usb_backup.storage.hasFileAccess
import app.phone_usb_backup.storage.openFileAccessSettings
import app.phone_usb_backup.backup.BackupController
import app.phone_usb_backup.backup.RegisterResult
import app.phone_usb_backup.data.SettingsRepository
import app.phone_usb_backup.ui.CalmCard
import app.phone_usb_backup.ui.CalmScreen
import app.phone_usb_backup.ui.SwitchRow
import app.phone_usb_backup.ui.Notice
import app.phone_usb_backup.ui.NoticeKind
import app.phone_usb_backup.ui.OutlinePill
import app.phone_usb_backup.ui.PrimaryPill
import app.phone_usb_backup.ui.ScreenTitle
import app.phone_usb_backup.ui.LinkText
import app.phone_usb_backup.ui.folders.FolderBrowser
import app.phone_usb_backup.ui.folders.FolderList
import app.phone_usb_backup.ui.folders.FoldersViewModel
import app.phone_usb_backup.ui.settings.rememberDrivePicker
import app.phone_usb_backup.ui.theme.CalmIcons
import app.phone_usb_backup.ui.theme.LocalCalm
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class SetupStep { WELCOME, FILES, DRIVE, FOLDERS, PERSONAL, NOTIFY }

/** The step Back goes to: the file access step is skipped when access is already given (it would move on by itself). */
internal fun previousStep(step: SetupStep, hasFileAccess: Boolean): SetupStep = when (step) {
    SetupStep.WELCOME, SetupStep.FILES -> SetupStep.WELCOME
    SetupStep.DRIVE -> if (hasFileAccess) SetupStep.WELCOME else SetupStep.FILES
    SetupStep.FOLDERS -> SetupStep.DRIVE
    SetupStep.PERSONAL -> SetupStep.FOLDERS
    SetupStep.NOTIFY -> SetupStep.PERSONAL
}

private const val STEPS = 6

@HiltViewModel
class SetupViewModel @Inject constructor(
    private val repo: SettingsRepository,
    private val controller: BackupController,
) : ViewModel() {
    private val _driveError = MutableStateFlow(false)
    val driveError: StateFlow<Boolean> = _driveError
    private val _driveLabel = MutableStateFlow<String?>(null)
    val driveLabel: StateFlow<String?> = _driveLabel

    fun setDefaultName(name: String) = viewModelScope.launch {
        repo.update(true) { if (it.phoneName.isBlank()) it.copy(phoneName = name) else it }
    }

    suspend fun phoneName(): String = repo.current().phoneName

    fun registerDrive(uri: Uri, onDone: () -> Unit) = viewModelScope.launch {
        val ok = runCatching { controller.registerDrive(uri, unlocked = true) }.getOrNull() == RegisterResult.SAVED
        _driveError.value = !ok
        if (ok) {
            _driveLabel.value = repo.current().driveLabel
            onDone()
        }
    }

    fun saveFolders(name: String, folders: List<String>, excludes: List<String>, sortPhotos: Boolean) = viewModelScope.launch {
        repo.update(true) { it.copy(phoneName = name.trim().ifBlank { it.phoneName }, folders = folders, excludes = excludes, sortPhotosByDate = sortPhotos) }
    }

    /** What the person allowed in the contacts and calendar step. */
    fun setExports(contacts: Boolean, calendar: Boolean) = viewModelScope.launch {
        repo.update(true) { it.copy(saveContacts = contacts, saveCalendar = calendar) }
    }

    fun finish() = viewModelScope.launch { repo.update(true) { it.copy(setupDone = true) } }
}

private fun deviceName(context: Context): String =
    AndroidSettings.Global.getString(context.contentResolver, AndroidSettings.Global.DEVICE_NAME)?.takeIf { it.isNotBlank() } ?: Build.MODEL

@Composable
fun SetupScreen(viewModel: SetupViewModel = hiltViewModel()) {
    val context = LocalContext.current
    var step by rememberSaveable { mutableStateOf(SetupStep.WELCOME) }
    val next = { s: SetupStep -> step = s }
    // Back goes one step back (the system gesture and the link at the top), never out of setup.
    val back: (() -> Unit)? = if (step == SetupStep.WELCOME) null else { { step = previousStep(step, hasFileAccess(context)) } }
    BackHandler(enabled = back != null) { back?.invoke() }
    when (step) {
        SetupStep.WELCOME -> StepPage(1, CalmIcons.Download, stringResource(R.string.setup_welcome_title), stringResource(R.string.setup_welcome_text)) {
            PrimaryPill(stringResource(R.string.setup_start), {
                viewModel.setDefaultName(deviceName(context))
                next(if (hasFileAccess(context)) SetupStep.DRIVE else SetupStep.FILES)
            }, height = 64.dp)
        }
        SetupStep.FILES -> {
            LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { if (hasFileAccess(context)) next(SetupStep.DRIVE) }
            // Android 8-10: once the question was refused (or "Don't ask again"), Android answers "no" without asking.
            // Then say so, and the button opens the app's page in Android's settings instead.
            var refused by rememberSaveable { mutableStateOf(false) }
            val legacy = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
                if (it.values.all { ok -> ok }) next(SetupStep.DRIVE) else refused = true
            }
            StepPage(2, CalmIcons.Lock, stringResource(R.string.setup_files_title), stringResource(R.string.setup_files_text), onBack = back) {
                if (refused) Notice(NoticeKind.WARN, stringResource(R.string.setup_files_refused))
                PrimaryPill(stringResource(if (refused) R.string.setup_files_open_settings else R.string.setup_files_button), {
                    if (Build.VERSION.SDK_INT >= 30 || refused) {
                        openFileAccessSettings(context) // below Android 11: the app's page, where Permissions are
                    } else {
                        legacy.launch(LEGACY_STORAGE_PERMISSIONS)
                    }
                }, height = 64.dp)
            }
        }
        SetupStep.DRIVE -> {
            val error by viewModel.driveError.collectAsStateWithLifecycle()
            val pick = rememberDrivePicker { viewModel.registerDrive(it) { next(SetupStep.FOLDERS) } }
            StepPage(3, CalmIcons.Usb, stringResource(R.string.setup_drive_title), stringResource(R.string.setup_drive_text), onBack = back) {
                if (error) Notice(NoticeKind.BAD, stringResource(R.string.setup_drive_error))
                PrimaryPill(stringResource(R.string.setup_drive_button), pick, height = 64.dp)
            }
        }
        SetupStep.FOLDERS -> {
            val folders: FoldersViewModel = hiltViewModel()
            val ui by folders.ui.collectAsStateWithLifecycle()
            var name by rememberSaveable { mutableStateOf<String?>(null) }
            if (name == null) androidx.compose.runtime.LaunchedEffect(Unit) { name = viewModel.phoneName() }
            var browsing by rememberSaveable { mutableStateOf(false) }
            var sortPhotos by rememberSaveable { mutableStateOf(true) }
            CalmScreen(gap = 14.dp, bottom = {
                PrimaryPill(stringResource(R.string.setup_folders_button), {
                    viewModel.saveFolders(name.orEmpty(), ui.selected, ui.excludes, sortPhotos)
                    next(SetupStep.PERSONAL)
                }, height = 64.dp, enabled = ui.loaded && ui.selected.isNotEmpty())
            }) {
                back?.let { BackLink(it) }
                Progress(4)
                ScreenTitle(stringResource(R.string.setup_folders_title), stringResource(R.string.setup_folders_text))
                OutlinedTextField(
                    name.orEmpty(), { name = it }, label = { Text(stringResource(R.string.setup_phone_name)) }, singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth(),
                )
                FolderList(ui, folders::toggle, sortPhotos)
                LinkText(stringResource(R.string.folders_add), { browsing = true })
                CalmCard(outlined = true) {
                    SwitchRow(
                        stringResource(R.string.settings_sort_photos), sortPhotos, { sortPhotos = it },
                        subtitle = stringResource(if (sortPhotos) R.string.settings_sort_photos_on else R.string.settings_sort_photos_off),
                    )
                }
                Notice(NoticeKind.INFO, stringResource(R.string.folders_map_note))
                Notice(NoticeKind.INFO, stringResource(R.string.folders_private_note))
            }
            if (browsing) FolderBrowser(folders::subfolders, { folders.addFolder(it); browsing = false }, { browsing = false })
        }
        SetupStep.PERSONAL -> {
            // Each switch follows its own answer: allowing only the calendar saves only the calendar.
            val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
                viewModel.setExports(granted[Manifest.permission.READ_CONTACTS] == true, granted[Manifest.permission.READ_CALENDAR] == true)
                next(SetupStep.NOTIFY)
            }
            StepPage(5, CalmIcons.Person, stringResource(R.string.setup_personal_title), stringResource(R.string.setup_personal_text), onBack = back) {
                PrimaryPill(stringResource(R.string.setup_personal_button), {
                    ask.launch(arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.READ_CALENDAR))
                }, height = 64.dp)
                OutlinePill(stringResource(R.string.action_not_now), { next(SetupStep.NOTIFY) })
            }
        }
        SetupStep.NOTIFY -> {
            val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { viewModel.finish() }
            StepPage(6, CalmIcons.Check, stringResource(R.string.setup_notify_title), stringResource(R.string.setup_notify_text), onBack = back) {
                PrimaryPill(stringResource(R.string.setup_notify_button), {
                    if (Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS) else viewModel.finish()
                }, height = 64.dp)
                OutlinePill(stringResource(R.string.action_not_now), { viewModel.finish() })
            }
        }
    }
}

@Composable
private fun Progress(current: Int) {
    val c = LocalCalm.current
    val label = stringResource(R.string.setup_step_of, current, STEPS)
    Row(Modifier.semantics { contentDescription = label }, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        (1..STEPS).forEach { i ->
            Box(Modifier.height(8.dp).width(if (i == current) 28.dp else 8.dp).clip(CircleShape).background(if (i <= current) c.primary else c.chip))
        }
    }
}

@Composable
private fun StepPage(
    number: Int, icon: ImageVector, title: String, text: String, onBack: (() -> Unit)? = null,
    buttons: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    val c = LocalCalm.current
    CalmScreen(top = if (onBack == null) 40.dp else 16.dp, gap = 22.dp, bottom = buttons) {
        onBack?.let { BackLink(it) }
        Progress(number)
        Box(Modifier.size(120.dp).clip(CircleShape).background(c.halo), contentAlignment = Alignment.Center) {
            Box(Modifier.size(96.dp).clip(CircleShape).background(c.primary), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = c.onPrimary, modifier = Modifier.size(48.dp))
            }
        }
        ScreenTitle(title)
        Text(text, style = MaterialTheme.typography.bodyLarge, color = c.textSecondary)
    }
}
