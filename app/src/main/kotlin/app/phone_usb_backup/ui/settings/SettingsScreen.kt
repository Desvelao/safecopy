package app.phone_usb_backup.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import app.phone_usb_backup.core.ExportKind
import app.phone_usb_backup.ui.Notice
import app.phone_usb_backup.ui.NoticeKind
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.phone_usb_backup.BuildConfig
import app.phone_usb_backup.R
import app.phone_usb_backup.storage.openAppSettings
import app.phone_usb_backup.storage.openNotificationSettings
import app.phone_usb_backup.backup.Notifications
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.phone_usb_backup.core.settings.ThemeMode
import app.phone_usb_backup.settings.AppLanguage
import app.phone_usb_backup.ui.BackLink
import app.phone_usb_backup.ui.CalmCard
import app.phone_usb_backup.ui.CalmScreen
import app.phone_usb_backup.ui.CardDivider
import app.phone_usb_backup.ui.LabelledPills
import app.phone_usb_backup.ui.OutlinePill
import app.phone_usb_backup.ui.PrimaryPill
import app.phone_usb_backup.ui.ScreenTitle
import app.phone_usb_backup.ui.SectionLabel
import app.phone_usb_backup.ui.SwitchRow
import app.phone_usb_backup.ui.ValueRow
import app.phone_usb_backup.ui.reminderInterval
import app.phone_usb_backup.ui.theme.CalmIcons
import app.phone_usb_backup.ui.theme.LocalCalm
import app.phone_usb_backup.ui.weekdayName
import kotlinx.coroutines.delay
import java.time.DayOfWeek

private enum class Dialog {
    UNLOCK, SET_PIN, REMINDER, DAY, THEME, LANGUAGE, ABOUT, RESET, REMOVE_PIN, RESTORE,
    ENCRYPT_INTRO, ENCRYPT_PASSWORD, ENCRYPT_RESUME, ENCRYPT_MENU, ENCRYPT_OFF, NEW_PASSWORD, SHOW_KEY,
}

/** What to open once the helper has typed the PIN (an enum, not a lambda, so it survives turning the phone). */
private enum class AfterUnlock { FOLDERS, FREE_UP, ENCRYPTION, REMINDER, SET_PIN, VERIFY_OFF, CONTACTS_OFF, CALENDAR_OFF }

@Composable
fun SettingsScreen(onBack: () -> Unit, onFolders: () -> Unit, onDrives: () -> Unit, onFreeUp: () -> Unit = {}, viewModel: SettingsViewModel = hiltViewModel()) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val unlocked by viewModel.unlocked.collectAsStateWithLifecycle()
    val s = settings ?: return
    val c = LocalCalm.current
    val context = LocalContext.current
    var dialog by rememberSaveable { mutableStateOf<Dialog?>(null) }
    var afterUnlock by rememberSaveable { mutableStateOf<AfterUnlock?>(null) }
    val open = !s.protected || unlocked
    val themeLabels = listOf(stringResource(R.string.theme_system), stringResource(R.string.theme_light), stringResource(R.string.theme_dark))
    var language by remember { mutableStateOf(AppLanguage.current(context)) }
    var canNotify by remember { mutableStateOf(Notifications.canPost(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { canNotify = Notifications.canPost(context) }
    val languages = listOf(AppLanguage.SYSTEM to stringResource(R.string.language_system)) +
        AppLanguage.supported.map { it to AppLanguage.nativeName(it) }

    fun run(action: AfterUnlock) = when (action) {
        AfterUnlock.FOLDERS -> onFolders()
        AfterUnlock.FREE_UP -> onFreeUp()
        AfterUnlock.ENCRYPTION -> dialog = when {
            s.encrypt -> Dialog.ENCRYPT_MENU
            viewModel.canResumeEncryption(s) -> Dialog.ENCRYPT_RESUME
            else -> Dialog.ENCRYPT_INTRO
        }
        AfterUnlock.REMINDER -> dialog = Dialog.REMINDER
        AfterUnlock.SET_PIN -> dialog = Dialog.SET_PIN
        AfterUnlock.VERIFY_OFF -> viewModel.setVerify(false)
        AfterUnlock.CONTACTS_OFF -> viewModel.setExport(ExportKind.CONTACTS, false)
        AfterUnlock.CALENDAR_OFF -> viewModel.setExport(ExportKind.CALENDAR, false)
    }

    fun guarded(action: AfterUnlock) {
        if (open) run(action) else {
            afterUnlock = action
            dialog = Dialog.UNLOCK
        }
    }

    // Saving contacts or the calendar is switched on only once Android allows reading them.
    var refused by rememberSaveable { mutableStateOf<ExportKind?>(null) }
    val askContacts = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) viewModel.setExport(ExportKind.CONTACTS, true) else refused = ExportKind.CONTACTS
    }
    val askCalendar = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) viewModel.setExport(ExportKind.CALENDAR, true) else refused = ExportKind.CALENDAR
    }
    fun export(kind: ExportKind, on: Boolean) {
        refused = null
        when {
            !on -> guarded(if (kind == ExportKind.CONTACTS) AfterUnlock.CONTACTS_OFF else AfterUnlock.CALENDAR_OFF)
            viewModel.allowed(kind) -> viewModel.setExport(kind, true)
            kind == ExportKind.CONTACTS -> askContacts.launch(viewModel.permission(kind))
            else -> askCalendar.launch(viewModel.permission(kind))
        }
    }

    LaunchedEffect(Unit) {
        viewModel.messages.collect { m ->
            context.toast(m.messageRes())
        }
    }

    CalmScreen(gap = 14.dp) {
        BackLink(onBack)
        if (s.protected && unlocked) HelperBanner(viewModel::remainingMs)
        ScreenTitle(stringResource(R.string.settings_title))

        // Grouped by topic. Rows that need the helper show their own lock and ask for the PIN (guarded).
        SectionLabel(stringResource(R.string.settings_section_appearance))
        CalmCard(outlined = true) {
            LabelledPills(
                stringResource(R.string.settings_text_size),
                listOf(stringResource(R.string.text_normal), stringResource(R.string.text_large)),
                if (s.largeText) 1 else 0,
            ) { viewModel.setLargeText(it == 1) }
            CardDivider()
            SwitchRow(
                stringResource(R.string.settings_high_contrast), s.highContrast, viewModel::setHighContrast,
                subtitle = stringResource(R.string.settings_high_contrast_note),
            )
            CardDivider()
            ValueRow(stringResource(R.string.settings_section_theme), themeLabels[s.theme.ordinal], { dialog = Dialog.THEME })
            CardDivider()
            ValueRow(
                stringResource(R.string.settings_section_language),
                languages.firstOrNull { it.first == language }?.second ?: languages[0].second,
                { dialog = Dialog.LANGUAGE },
            )
        }

        SectionLabel(stringResource(R.string.settings_section_save))
        CalmCard(outlined = true) {
            val folderCount = s.folders.size
            ValueRow(stringResource(R.string.settings_folders), pluralStringResource(R.plurals.folders_count, folderCount, folderCount), { guarded(AfterUnlock.FOLDERS) }, locked = !open)
            CardDivider()
            SwitchRow(stringResource(R.string.settings_sort_photos), s.sortPhotosByDate, viewModel::setSortPhotos, subtitle = stringResource(if (s.sortPhotosByDate) R.string.settings_sort_photos_on else R.string.settings_sort_photos_off))
            CardDivider()
            SwitchRow(stringResource(R.string.settings_contacts), s.saveContacts, { export(ExportKind.CONTACTS, it) }, subtitle = stringResource(R.string.settings_contacts_note))
            CardDivider()
            SwitchRow(stringResource(R.string.settings_calendar), s.saveCalendar, { export(ExportKind.CALENDAR, it) }, subtitle = stringResource(R.string.settings_calendar_note))
            refused?.let { kind ->
                Notice(
                    NoticeKind.WARN,
                    stringResource(if (kind == ExportKind.CONTACTS) R.string.settings_contacts_refused else R.string.settings_calendar_refused),
                    action = stringResource(R.string.settings_open_phone_settings) to { openAppSettings(context) },
                )
                androidx.compose.foundation.layout.Spacer(Modifier.size(10.dp))
            }
        }

        // Drives, the files on them and checking the backup have their own screen; its rows ask for the PIN themselves.
        SectionLabel(stringResource(R.string.settings_section_drives))
        CalmCard(outlined = true) {
            ValueRow(
                stringResource(R.string.settings_section_drives),
                when {
                    s.rotating -> stringResource(R.string.drives_summary_both)
                    else -> s.driveLabel ?: stringResource(R.string.settings_drive_none)
                },
                onDrives,
            )
        }

        SectionLabel(stringResource(R.string.settings_section_safety))
        CalmCard(outlined = true) {
            // Turning checking on is always allowed; turning it off makes backups weaker, so it needs the helper.
            SwitchRow(
                stringResource(R.string.settings_verify), s.verifyCopies,
                { on -> if (on) viewModel.setVerify(true) else guarded(AfterUnlock.VERIFY_OFF) },
                subtitle = stringResource(R.string.settings_verify_note),
            )
            CardDivider()
            // Encryption: a mistake can make backups unreadable, so every step is the helper's.
            ValueRow(
                stringResource(R.string.settings_encrypt), stringResource(if (s.encrypt) R.string.settings_encrypt_on else R.string.settings_encrypt_off),
                { guarded(AfterUnlock.ENCRYPTION) }, locked = !open, subtitle = stringResource(R.string.settings_encrypt_note),
            )
        }

        SectionLabel(stringResource(R.string.settings_section_reminders))
        // Reminders and results are notifications: say so when the phone does not let the app show them.
        if (s.reminderEnabled && !canNotify) {
            Notice(
                NoticeKind.WARN, stringResource(R.string.settings_notify_off_text), CalmIcons.Alert,
                title = stringResource(R.string.settings_notify_off_title),
                action = stringResource(R.string.settings_notify_off_action) to { openNotificationSettings(context) },
            )
        }
        CalmCard(outlined = true) {
            ValueRow(stringResource(R.string.settings_reminder), reminderInterval(s.reminderEnabled, s.reminderWeeks), { guarded(AfterUnlock.REMINDER) }, locked = !open)
            CardDivider()
            ValueRow(stringResource(R.string.settings_reminder_day), weekdayName(s.reminderDay), { dialog = Dialog.DAY })
            CardDivider()
            SwitchRow(stringResource(R.string.settings_sound), s.soundWhenDone, viewModel::setSound)
            CardDivider()
            SwitchRow(
                stringResource(R.string.settings_speak), s.speakWhenDone, viewModel::setSpeak,
                subtitle = stringResource(R.string.settings_speak_note),
            )
        }

        SectionLabel(stringResource(R.string.settings_section_space))
        CalmCard(outlined = true) {
            // Deletes from the phone (after checking each copy on the drive), so only the helper opens it.
            ValueRow(stringResource(R.string.settings_free_up), null, { guarded(AfterUnlock.FREE_UP) }, locked = !open, subtitle = stringResource(R.string.settings_free_up_note))
        }

        SectionLabel(stringResource(R.string.settings_section_pin))
        CalmCard(outlined = true) {
            ValueRow(
                stringResource(R.string.settings_pin), stringResource(if (s.protected) R.string.settings_pin_on else R.string.settings_pin_off),
                { guarded(AfterUnlock.SET_PIN) }, locked = !open,
            )
            if (open) {
                if (s.protected) {
                    CardDivider()
                    ValueRow(stringResource(R.string.settings_pin_remove), null, { dialog = Dialog.REMOVE_PIN })
                }
                CardDivider()
                ValueRow(stringResource(R.string.settings_restore), null, { dialog = Dialog.RESTORE })
            }
        }
        Text(
            stringResource(if (s.protected) R.string.settings_helper_note else R.string.settings_helper_note_no_pin),
            style = MaterialTheme.typography.bodySmall, color = c.textSecondary,
        )
        when {
            s.protected && !unlocked -> PrimaryPill(stringResource(R.string.settings_unlock), { afterUnlock = null; dialog = Dialog.UNLOCK })
            s.protected && unlocked -> OutlinePill(stringResource(R.string.settings_lock_now), viewModel::lock)
            else -> PrimaryPill(stringResource(R.string.settings_set_pin), { dialog = Dialog.SET_PIN })
        }

        TextButton({ dialog = Dialog.ABOUT }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(
                stringResource(R.string.settings_version, stringResource(R.string.app_name), BuildConfig.VERSION_NAME),
                style = MaterialTheme.typography.bodySmall, color = c.textSecondary, textAlign = TextAlign.Center,
            )
        }
    }

    when (dialog) {
        Dialog.UNLOCK -> UnlockDialog(
            check = viewModel::unlock,
            onDone = { dialog = null; afterUnlock?.let(::run); afterUnlock = null },
            onDismiss = { dialog = null },
            onForgot = { dialog = Dialog.RESET },
        )
        Dialog.SET_PIN -> SetPinDialog({ viewModel.setPin(it); dialog = null }, { dialog = null })
        Dialog.REMINDER -> {
            val weeks = listOf(0, 1, 2, 4)
            ChoiceDialog(
                stringResource(R.string.settings_reminder),
                listOf(
                    stringResource(R.string.reminder_off), stringResource(R.string.reminder_weekly),
                    stringResource(R.string.reminder_weeks, 2), stringResource(R.string.reminder_weeks, 4),
                ),
                if (!s.reminderEnabled) 0 else weeks.indexOf(s.reminderWeeks).coerceAtLeast(1),
                { viewModel.setReminder(weeks[it]) }, { dialog = null },
            )
        }
        Dialog.DAY -> {
            val days = DayOfWeek.entries
            ChoiceDialog(stringResource(R.string.settings_reminder_day), days.map { weekdayName(it) }, days.indexOf(s.reminderDay), { viewModel.setReminderDay(days[it]) }, { dialog = null })
        }
        Dialog.THEME -> ChoiceDialog(
            stringResource(R.string.settings_section_theme), themeLabels, s.theme.ordinal,
            { viewModel.setTheme(ThemeMode.entries[it]) }, { dialog = null },
        )
        Dialog.LANGUAGE -> ChoiceDialog(
            stringResource(R.string.settings_section_language), languages.map { it.second },
            languages.indexOfFirst { it.first == language },
            { i ->
                val tag = languages[i].first
                if (tag != language) {
                    language = tag
                    AppLanguage.set(context, tag)
                    AppLanguage.applyInPlace(context, tag)
                }
            },
            { dialog = null },
        )
        // ConfirmDialog and ChoiceDialog close themselves after the action: only clear the dialog if it is still this one.
        Dialog.ENCRYPT_INTRO -> ConfirmDialog(
            stringResource(R.string.encrypt_intro_title), stringResource(R.string.encrypt_intro_text), stringResource(R.string.action_next),
            { dialog = Dialog.ENCRYPT_PASSWORD }, { if (dialog == Dialog.ENCRYPT_INTRO) dialog = null },
        )
        Dialog.ENCRYPT_PASSWORD -> NewPasswordDialog(
            stringResource(R.string.encrypt_password_title), stringResource(R.string.encrypt_password_text),
            { viewModel.prepareEncryption(it); dialog = null }, { dialog = null },
        )
        Dialog.ENCRYPT_RESUME -> ConfirmDialog(
            stringResource(R.string.settings_encrypt), stringResource(R.string.encrypt_resume_text), stringResource(R.string.encrypt_resume_confirm),
            viewModel::resumeEncryption, { dialog = null },
        )
        Dialog.ENCRYPT_MENU -> ActionDialog(
            stringResource(R.string.settings_encrypt),
            listOf(stringResource(R.string.encrypt_show_key), stringResource(R.string.encrypt_change_password), stringResource(R.string.encrypt_turn_off)),
            { dialog = listOf(Dialog.SHOW_KEY, Dialog.NEW_PASSWORD, Dialog.ENCRYPT_OFF)[it] }, { if (dialog == Dialog.ENCRYPT_MENU) dialog = null },
        )
        Dialog.SHOW_KEY -> viewModel.recoveryKey()?.let { RecoveryKeyDialog(it, null, {}, { dialog = null }) } ?: run { dialog = null }
        Dialog.NEW_PASSWORD -> NewPasswordDialog(
            stringResource(R.string.encrypt_change_password), stringResource(R.string.encrypt_new_password_text),
            { viewModel.changePassword(it); dialog = null }, { dialog = null },
        )
        Dialog.ENCRYPT_OFF -> ConfirmDialog(
            stringResource(R.string.encrypt_turn_off), stringResource(R.string.encrypt_off_text), stringResource(R.string.encrypt_off_confirm),
            viewModel::disableEncryption, { dialog = null },
        )
        Dialog.ABOUT -> AboutDialog { dialog = null }
        Dialog.RESET -> ConfirmDialog(
            stringResource(R.string.reset_title), stringResource(R.string.reset_text), stringResource(R.string.reset_confirm),
            viewModel::resetApp, { dialog = null },
        )
        Dialog.REMOVE_PIN -> ConfirmDialog(
            stringResource(R.string.settings_pin_remove), stringResource(R.string.pin_remove_text), stringResource(R.string.pin_remove_confirm),
            viewModel::removePin, { dialog = null },
        )
        Dialog.RESTORE -> ConfirmDialog(
            stringResource(R.string.settings_restore), stringResource(R.string.restore_text), stringResource(R.string.restore_confirm),
            viewModel::restoreLastWorking, { dialog = null },
        )
        null -> {}
    }
    val pending by viewModel.pending.collectAsStateWithLifecycle()
    val preparing by viewModel.preparing.collectAsStateWithLifecycle()
    if (preparing) WorkingDialog(stringResource(R.string.encrypt_preparing))
    pending?.let { p ->
        RecoveryKeyDialog(p.identity.toString(), stringResource(R.string.encrypt_turn_on), viewModel::confirmEncryption, viewModel::cancelEncryption)
    }
}

/** While the key is made (scrypt takes about a second). */
@Composable
private fun WorkingDialog(text: String) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = {}, confirmButton = {},
        text = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                androidx.compose.material3.CircularProgressIndicator(Modifier.size(28.dp), color = LocalCalm.current.primary)
                Text(text, style = MaterialTheme.typography.bodyLarge)
            }
        },
    )
}

/** "Helper mode · locks again in 5 minutes", counting down. */
@Composable
fun HelperBanner(remainingMs: () -> Long) {
    val c = LocalCalm.current
    val minutes by produceState(((remainingMs() + 59_999) / 60_000).toInt()) {
        while (true) {
            value = ((remainingMs() + 59_999) / 60_000).toInt()
            delay(5_000)
        }
    }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.warningBg).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(CalmIcons.Unlocked, null, tint = c.warning, modifier = Modifier.size(18.dp))
        Text(pluralStringResource(R.plurals.helper_mode_banner, minutes, minutes), style = MaterialTheme.typography.bodySmall, color = c.text)
    }
}

