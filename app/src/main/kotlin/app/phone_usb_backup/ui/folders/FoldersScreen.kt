package app.phone_usb_backup.ui.folders

import app.phone_usb_backup.core.DriveLayout
import app.phone_usb_backup.ui.preview.PreviewVariants
import app.phone_usb_backup.ui.preview.PreviewVariant
import app.phone_usb_backup.ui.preview.PreviewFrame
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.Preview
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.phone_usb_backup.R
import app.phone_usb_backup.core.settings.FolderCategory
import app.phone_usb_backup.ui.BackLink
import app.phone_usb_backup.ui.CalmCard
import app.phone_usb_backup.ui.CalmScreen
import app.phone_usb_backup.ui.CardDivider
import app.phone_usb_backup.ui.LinkText
import app.phone_usb_backup.ui.Notice
import app.phone_usb_backup.ui.NoticeKind
import app.phone_usb_backup.ui.PrimaryPill
import app.phone_usb_backup.ui.ScreenTitle
import app.phone_usb_backup.ui.settings.ConfirmDialog
import app.phone_usb_backup.ui.settings.HelperBanner
import app.phone_usb_backup.ui.settings.SettingsMessage
import app.phone_usb_backup.ui.settings.toast
import app.phone_usb_backup.ui.size
import app.phone_usb_backup.ui.theme.CalmIcons
import app.phone_usb_backup.ui.theme.LocalCalm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun categoryLabel(cat: FolderCategory?, folder: String): String = when (cat) {
    FolderCategory.CAMERA -> stringResource(R.string.folder_camera)
    FolderCategory.PICTURES -> stringResource(R.string.folder_pictures)
    FolderCategory.WHATSAPP -> stringResource(R.string.folder_whatsapp)
    FolderCategory.WHATSAPP_BUSINESS -> stringResource(R.string.folder_whatsapp_business)
    FolderCategory.DOWNLOADS -> stringResource(R.string.folder_downloads)
    FolderCategory.DOCUMENTS -> stringResource(R.string.folder_documents)
    FolderCategory.MOVIES -> stringResource(R.string.folder_movies)
    FolderCategory.RECORDINGS -> stringResource(R.string.folder_recordings)
    FolderCategory.MUSIC -> stringResource(R.string.folder_music)
    null -> folder
}

/** The checkbox list of folders; also used by first-run setup. */
@Composable
fun FolderList(ui: FoldersUi, onToggle: (FolderRow) -> Unit, sortPhotos: Boolean = ui.sortPhotos) {
    val c = LocalCalm.current
    val layout = DriveLayout("", sortPhotos = sortPhotos)
    CalmCard {
        ui.rows.forEachIndexed { i, row ->
            if (i > 0) CardDivider()
            Row(
                Modifier.fillMaxWidth().heightIn(min = 52.dp).toggleable(row.checked, role = Role.Checkbox) { onToggle(row) }.padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Checkbox(row.checked, null, colors = CheckboxDefaults.colors(checkedColor = c.primary, checkmarkColor = c.onPrimary))
                Column(Modifier.weight(1f)) {
                    Text(categoryLabel(row.category, row.folders.first()), style = MaterialTheme.typography.bodyLarge)
                    // Preset rows have a friendly name: also show which folder(s) on the phone they stand for.
                    // (A folder the helper added is labelled by its path already.)
                    if (row.category != null) {
                        row.folders.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = c.textSecondary) }
                    }
                    // Where it goes on the drive: written out, so it does not rely on colour or position.
                    val onDrive = layout.driveFolderFor(row.folders.first())
                    Text(stringResource(R.string.folders_on_drive, onDrive), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                }
                Text(row.bytes?.let { size(it) } ?: "…", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FoldersScreen(onBack: () -> Unit, viewModel: FoldersViewModel = hiltViewModel()) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val unlocked by viewModel.unlocked.collectAsStateWithLifecycle()
    val c = LocalCalm.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var browsing by rememberSaveable { mutableStateOf(false) }
    var addingRule by rememberSaveable { mutableStateOf(false) }
    var confirmingRestore by rememberSaveable { mutableStateOf(false) }
    var confirmingLeave by rememberSaveable { mutableStateOf(false) }
    // Changes here only count after "Save and lock": never drop them silently on the way out.
    val leave = { if (ui.changed) confirmingLeave = true else onBack() }
    BackHandler(enabled = ui.changed) { confirmingLeave = true }
    val save: () -> Unit = {
        scope.launch {
            if (viewModel.saveAndLock()) onBack() else context.toast(R.string.msg_locked)
        }
    }

    CalmScreen(gap = 14.dp, bottom = {
        PrimaryPill(stringResource(R.string.folders_save), save, enabled = ui.loaded && ui.selected.isNotEmpty()) // backing up nothing would still look fine: never save that
        LinkText(stringResource(R.string.settings_restore), { confirmingRestore = true }, Modifier.align(Alignment.CenterHorizontally))
    }) {
        BackLink(leave)
        if (unlocked) HelperBanner(viewModel::remainingMs)
        ScreenTitle(stringResource(R.string.folders_title), stringResource(R.string.folders_subtitle))
        FolderList(ui, viewModel::toggle)
        if (ui.loaded && ui.selected.isEmpty()) Notice(NoticeKind.WARN, stringResource(R.string.folders_none_selected))
        LinkText(stringResource(R.string.folders_add), { browsing = true })
        Notice(NoticeKind.INFO, stringResource(R.string.folders_map_note))
        Notice(NoticeKind.INFO, stringResource(R.string.folders_private_note))
        Text(stringResource(R.string.folders_skip), style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ui.excludes.forEach { rule ->
                Row(
                    Modifier.heightIn(min = 48.dp).clip(CircleShape).background(c.muted).clickable(role = Role.Button) { viewModel.removeRule(rule) }
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(rule, style = MaterialTheme.typography.bodySmall)
                    Icon(CalmIcons.Cross, stringResource(R.string.folders_remove_rule, rule), tint = c.textSecondary, modifier = Modifier.size(16.dp))
                }
            }
            Row(
                Modifier.heightIn(min = 48.dp).clip(CircleShape).border(c.thinBorder, c.outline, CircleShape).clickable(role = Role.Button) { addingRule = true }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) { Text(stringResource(R.string.folders_add_rule), style = MaterialTheme.typography.bodySmall, color = c.primary) }
        }
    }

    if (confirmingLeave) {
        AlertDialog(
            onDismissRequest = { confirmingLeave = false },
            title = { Text(stringResource(R.string.folders_leave_title)) },
            text = { Text(stringResource(R.string.folders_leave_text), style = MaterialTheme.typography.bodyLarge) },
            confirmButton = {
                TextButton({ confirmingLeave = false; save() }, Modifier.heightIn(min = 48.dp), enabled = ui.selected.isNotEmpty()) {
                    Text(stringResource(R.string.folders_save))
                }
            },
            dismissButton = {
                TextButton({ confirmingLeave = false; onBack() }, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.folders_leave_discard)) }
            },
        )
    }
    if (confirmingRestore) {
        ConfirmDialog(
            stringResource(R.string.settings_restore), stringResource(R.string.restore_text), stringResource(R.string.restore_confirm),
            {
                scope.launch {
                    when (viewModel.restoreLastWorking()) {
                        SettingsMessage.RESTORED -> { context.toast(R.string.msg_restored); onBack() }
                        SettingsMessage.LOCKED -> context.toast(R.string.msg_locked)
                        else -> context.toast(R.string.msg_nothing_to_restore)
                    }
                }
            },
            { confirmingRestore = false },
        )
    }
    if (browsing) FolderBrowser(viewModel::subfolders, { viewModel.addFolder(it); browsing = false }, { browsing = false })
    if (addingRule) {
        var text by rememberSaveable { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { addingRule = false },
            title = { Text(stringResource(R.string.folders_add_rule_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.folders_add_rule_text), style = MaterialTheme.typography.bodyMedium)
                    OutlinedTextField(
                        text, { text = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.folders_add_rule_title)) }, // TalkBack reads more than "edit box"
                    )
                }
            },
            confirmButton = { TextButton({ viewModel.addRule(text); addingRule = false }, Modifier.heightIn(min = 48.dp), enabled = text.isNotBlank()) { Text(stringResource(R.string.action_add)) } },
            dismissButton = { TextButton({ addingRule = false }, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

/** A small browser of shared storage: open folders, then choose one. */
@Composable
internal fun FolderBrowser(list: (String) -> List<String>, onChoose: (String) -> Unit, onDismiss: () -> Unit) {
    var path by rememberSaveable { mutableStateOf("") }
    // Listing a big folder can take a while on a slow phone: never on the main thread.
    val children by produceState<List<String>?>(null, path) { value = null; value = withContext(Dispatchers.IO) { list(path) } }
    val c = LocalCalm.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (path.isEmpty()) stringResource(R.string.folders_browser_title) else path) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                if (path.isNotEmpty()) {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { path = path.substringBeforeLast('/', "") },
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(CalmIcons.Back, null, tint = c.primary, modifier = Modifier.size(20.dp))
                        Text(stringResource(R.string.action_up), color = c.primary, style = MaterialTheme.typography.bodyLarge)
                    }
                }
                val shown = children
                when {
                    shown == null -> Text(stringResource(R.string.folders_browser_loading), color = c.textSecondary)
                    shown.isEmpty() -> Text(stringResource(R.string.folders_browser_empty), color = c.textSecondary)
                }
                shown.orEmpty().forEach { child ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button) { path = child },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(child.substringAfterLast('/'), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        Icon(CalmIcons.Chevron, null, tint = c.textSecondary, modifier = Modifier.size(18.dp))
                    }
                }
            }
        },
        confirmButton = {
            TextButton({ onChoose(path) }, Modifier.heightIn(min = 48.dp), enabled = path.isNotEmpty()) { Text(stringResource(R.string.folders_browser_choose)) }
        },
        dismissButton = { TextButton(onDismiss, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Preview(widthDp = 380)
@Composable
private fun FolderListPreview(@PreviewParameter(PreviewVariants::class) variant: PreviewVariant) = PreviewFrame(variant) {
    Column(Modifier.padding(24.dp)) {
        FolderList(
            FoldersUi(
                rows = listOf(
                    FolderRow(listOf("DCIM"), FolderCategory.CAMERA, true, 3_000_000),
                    FolderRow(DriveLayout.WHATSAPP_ROOTS, FolderCategory.WHATSAPP, true, 120_000_000),
                    FolderRow(listOf("Notes/Family"), null, true, 4_000),
                ),
                loaded = true,
            ),
            onToggle = {},
        )
    }
}

