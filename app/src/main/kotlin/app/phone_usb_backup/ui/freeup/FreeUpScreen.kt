package app.phone_usb_backup.ui.freeup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.phone_usb_backup.R
import app.phone_usb_backup.core.DriveCheck
import app.phone_usb_backup.ui.BackLink
import app.phone_usb_backup.ui.CalmCard
import app.phone_usb_backup.ui.CalmScreen
import app.phone_usb_backup.ui.CardDivider
import app.phone_usb_backup.ui.Notice
import app.phone_usb_backup.ui.NoticeKind
import app.phone_usb_backup.ui.PrimaryPill
import app.phone_usb_backup.ui.ScreenTitle
import app.phone_usb_backup.ui.settings.ConfirmDialog
import app.phone_usb_backup.ui.settings.HelperBanner
import app.phone_usb_backup.ui.settings.toast
import androidx.compose.ui.platform.LocalContext
import androidx.activity.compose.BackHandler
import app.phone_usb_backup.ui.size
import app.phone_usb_backup.ui.theme.CalmIcons
import app.phone_usb_backup.ui.theme.LocalCalm

/**
 * "Free up space" (helper only, behind the PIN): folders of phone files that are safely on the drive. The helper picks
 * folders, confirms, and each file is checked against the drive again before it is deleted from the phone.
 */
@Composable
fun FreeUpScreen(onBack: () -> Unit, viewModel: FreeUpViewModel = hiltViewModel()) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val unlocked by viewModel.unlocked.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // While files are being deleted the screen stays, so the result (and any file kept back) is seen.
    BackHandler(enabled = ui is FreeUpUi.Working) {}
    val c = LocalCalm.current
    var confirming by rememberSaveable { mutableStateOf(false) }
    val ready = ui as? FreeUpUi.Ready
    val bottom: (@Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit)? = when (val u = ui) {
        is FreeUpUi.Ready -> if (u.groups.isEmpty()) null else {
            {
                PrimaryPill(
                    if (u.files == 0) stringResource(R.string.freeup_choose)
                    else pluralStringResource(R.plurals.freeup_delete_button, u.files, u.files, size(u.bytes)),
                    { confirming = true }, enabled = u.files > 0, height = 64.dp,
                )
            }
        }
        is FreeUpUi.Done -> { { PrimaryPill(stringResource(R.string.action_finish), onBack, height = 64.dp) } }
        else -> null
    }
    CalmScreen(gap = 16.dp, bottom = bottom) {
        if (ui !is FreeUpUi.Working) BackLink(onBack)
        if (unlocked) HelperBanner(viewModel::remainingMs)
        val drive = ready?.drive ?: stringResource(R.string.freeup_drive_generic)
        ScreenTitle(stringResource(R.string.freeup_title), if (ready != null && ready.groups.isNotEmpty()) stringResource(R.string.freeup_subtitle, drive) else null)
        when (val u = ui) {
            FreeUpUi.Loading -> Text(stringResource(R.string.freeup_scanning), style = MaterialTheme.typography.bodyLarge, color = c.textSecondary)
            FreeUpUi.Busy -> Notice(NoticeKind.INFO, stringResource(R.string.freeup_busy))
            is FreeUpUi.NoDrive -> Notice(
                NoticeKind.WARN,
                stringResource(if (u.check == DriveCheck.NOT_YOURS) R.string.browse_not_yours else R.string.browse_no_drive),
                icon = CalmIcons.Usb, action = stringResource(R.string.browse_try_again) to { viewModel.load() },
            )
            is FreeUpUi.Ready -> if (u.groups.isEmpty()) {
                Notice(NoticeKind.INFO, stringResource(R.string.freeup_none))
            } else {
                CalmCard {
                    u.groups.forEachIndexed { i, g ->
                        if (i > 0) CardDivider()
                        val on = g.folder in u.selected
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(on, role = Role.Checkbox) { viewModel.toggle(g.folder) }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Checkbox(on, null, colors = CheckboxDefaults.colors(checkedColor = c.primary, checkmarkColor = c.onPrimary))
                            Column(Modifier.weight(1f)) {
                                // Files at the top of the phone's storage: "The main folder", not a bare "/".
                                Text(g.folder.ifEmpty { stringResource(R.string.restore_top_folder).replaceFirstChar { it.titlecase() } }, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    pluralStringResource(R.plurals.freeup_folder_line, g.files.size, g.files.size, size(g.bytes)),
                                    style = MaterialTheme.typography.bodySmall, color = c.textSecondary,
                                )
                            }
                        }
                    }
                }
                Text(stringResource(R.string.freeup_note), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            }
            is FreeUpUi.Working -> {
                Text(stringResource(R.string.freeup_working), style = MaterialTheme.typography.bodyLarge)
                LinearProgressIndicator(
                    progress = { if (u.total == 0) 0f else u.done.toFloat() / u.total },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 8.dp), color = c.primary, trackColor = c.halo,
                )
                Text(stringResource(R.string.freeup_progress, u.done, u.total), style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
            }
            is FreeUpUi.Done -> {
                val r = u.result
                Notice(NoticeKind.GOOD, stringResource(R.string.freeup_done_text, size(r.freedBytes)), title = stringResource(R.string.freeup_done_title))
                if (r.kept.isNotEmpty()) Notice(NoticeKind.WARN, pluralStringResource(R.plurals.freeup_kept, r.kept.size, r.kept.size))
                if (r.driveLost) Notice(NoticeKind.WARN, stringResource(R.string.freeup_drive_lost), icon = CalmIcons.Usb)
            }
        }
    }
    if (confirming && ready != null) {
        val drive = ready.drive ?: stringResource(R.string.freeup_drive_generic)
        ConfirmDialog(
            stringResource(R.string.freeup_confirm_title),
            pluralStringResource(R.plurals.freeup_confirm_text, ready.files, ready.files, size(ready.bytes), drive),
            stringResource(R.string.freeup_confirm), { viewModel.freeUp { context.toast(R.string.msg_locked) } }, { confirming = false },
        )
    }
}
