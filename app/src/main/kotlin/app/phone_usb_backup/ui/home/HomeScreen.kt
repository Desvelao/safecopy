package app.phone_usb_backup.ui.home

import app.phone_usb_backup.ui.formatCount
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import app.phone_usb_backup.ui.settings.UnlockKeyDialog
import androidx.compose.runtime.remember
import java.text.NumberFormat
import androidx.compose.ui.platform.LocalConfiguration
import app.phone_usb_backup.backup.EndKind
import app.phone_usb_backup.backup.endKind
import app.phone_usb_backup.backup.endMessage
import app.phone_usb_backup.backup.onlyCloses
import app.phone_usb_backup.backup.label
import app.phone_usb_backup.backup.problem
import app.phone_usb_backup.backup.problemOf
import app.phone_usb_backup.core.RunSummary
import app.phone_usb_backup.ui.preview.PreviewVariants
import app.phone_usb_backup.ui.preview.PreviewVariant
import app.phone_usb_backup.ui.preview.PreviewFrame
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.Preview
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.phone_usb_backup.R
import app.phone_usb_backup.backup.RunState
import app.phone_usb_backup.backup.checkMessage
import app.phone_usb_backup.core.CheckSummary
import app.phone_usb_backup.core.ExportKind
import app.phone_usb_backup.core.ExportOutcome
import app.phone_usb_backup.core.DriveCheck
import app.phone_usb_backup.core.HelpAction
import app.phone_usb_backup.core.Light
import app.phone_usb_backup.core.Progress
import app.phone_usb_backup.core.RunOutcome
import app.phone_usb_backup.core.TimeEstimator
import app.phone_usb_backup.ui.Badge
import app.phone_usb_backup.ui.CalmCard
import app.phone_usb_backup.ui.CalmScreen
import app.phone_usb_backup.ui.CardDivider
import app.phone_usb_backup.ui.Notice
import app.phone_usb_backup.ui.NoticeKind
import app.phone_usb_backup.ui.OutlinePill
import app.phone_usb_backup.ui.PrimaryPill
import app.phone_usb_backup.ui.ProblemNotice
import app.phone_usb_backup.storage.openAppSettings
import app.phone_usb_backup.storage.openFileAccessSettings
import app.phone_usb_backup.ui.StatusBadge
import app.phone_usb_backup.ui.driveName
import app.phone_usb_backup.ui.duration
import app.phone_usb_backup.ui.reminderText
import app.phone_usb_backup.ui.size
import app.phone_usb_backup.ui.theme.CalmIcons
import app.phone_usb_backup.ui.theme.LocalCalm

@Composable
fun HomeScreen(
    onSettings: () -> Unit,
    onHistory: () -> Unit,
    onUseOtherDrive: () -> Unit,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val run by viewModel.runState.collectAsStateWithLifecycle()
    val prompt by viewModel.prompt.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }
    DriveEvents { viewModel.refresh(fromMount = it) }
    val context = LocalContext.current
    var askKey by rememberSaveable { mutableStateOf(false) }
    // The one action of each problem (see Problem.action).
    val onAction: (HelpAction) -> Unit = { action ->
        when (action) {
            HelpAction.TRY_AGAIN -> if (run is RunState.Checked) viewModel.checkAgain() else viewModel.start()
            HelpAction.OPEN_FILE_ACCESS -> {
                viewModel.finish()
                openFileAccessSettings(context)
            }
            HelpAction.USE_THIS_DRIVE -> onUseOtherDrive()
            HelpAction.CHARGE, HelpAction.ASK_HELPER, HelpAction.CONTINUE_LATER -> viewModel.finish()
            HelpAction.ENTER_PASSWORD -> askKey = true
        }
    }
    if (askKey) {
        UnlockKeyDialog(viewModel::unlockKey, { askKey = false; viewModel.finish() }, { askKey = false })
    }

    when (val r = run) {
        is RunState.Preparing -> RunningView(null, viewModel::stop, viewModel.checkingBackup)
        is RunState.Running -> RunningView(r.progress, viewModel::stop, viewModel.checkingBackup)
        is RunState.Finished -> DoneView(r, ui.settings.verifyCopies, viewModel::finish, onAction)
        is RunState.Checked -> CheckedView(r, viewModel::finish, onAction, viewModel::start)
        else -> MainView(ui, r, viewModel::start, viewModel::finish, onSettings, onHistory, onAction)
    }

    if (prompt) {
        AlertDialog(
            onDismissRequest = viewModel::dismissPrompt,
            title = { Text(stringResource(R.string.plugin_title)) },
            text = { Text(stringResource(R.string.plugin_text), style = MaterialTheme.typography.bodyLarge) },
            confirmButton = { TextButton(viewModel::start, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.backup_now)) } },
            dismissButton = { TextButton(viewModel::dismissPrompt, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.action_not_now)) } },
        )
    }
}

/** Calls [onEvent] (true = mounted) when a drive is plugged in or removed while the screen is shown. */
@Composable
private fun DriveEvents(onEvent: (Boolean) -> Unit) {
    val context = LocalContext.current
    DisposableEffect(Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) = onEvent(intent.action == Intent.ACTION_MEDIA_MOUNTED)
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_MEDIA_MOUNTED)
            addAction(Intent.ACTION_MEDIA_UNMOUNTED)
            addAction(Intent.ACTION_MEDIA_REMOVED)
            addAction(Intent.ACTION_MEDIA_EJECT)
            addDataScheme("file")
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { context.unregisterReceiver(receiver) }
    }
}

@Composable
private fun MainView(
    ui: HomeUi,
    run: RunState,
    onStart: () -> Unit,
    onDismiss: () -> Unit,
    onSettings: () -> Unit,
    onHistory: () -> Unit,
    onAction: (HelpAction) -> Unit,
) {
    val c = LocalCalm.current
    val check = ui.drive?.check
    CalmScreen(top = 36.dp, gap = 18.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
                Text(statusLine(ui), style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
            }
            val locked = ui.settings.protected && !ui.unlocked
            Box(
                Modifier.size(48.dp).clip(CircleShape).background(c.chip).clickable(role = Role.Button, onClick = onSettings),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (locked) CalmIcons.Lock else CalmIcons.Settings,
                    stringResource(if (locked) R.string.settings_locked_cd else R.string.settings_title),
                    tint = c.textSecondary, modifier = Modifier.size(22.dp),
                )
            }
        }

        CalmCard {
            val step1 = when (check) {
                DriveCheck.OK -> Badge.DONE
                DriveCheck.NOT_YOURS, DriveCheck.NEW_DRIVE -> Badge.BAD
                else -> Badge.ACTIVE
            }
            StepRow(step1, 1, stringResource(R.string.step_plug_in), when (check) {
                DriveCheck.OK -> {
                    val free = ui.drive?.freeBytes
                    val inUse = ui.driveInUse
                    when {
                        free == null -> stringResource(R.string.step_done)
                        inUse != null -> stringResource(R.string.step_plug_in_done_drive, driveName(inUse), size(free))
                        else -> stringResource(R.string.step_plug_in_done_free, size(free))
                    }
                }
                DriveCheck.NOT_YOURS -> stringResource(R.string.step_plug_in_not_yours)
                DriveCheck.NEW_DRIVE -> stringResource(R.string.problem_new_drive_title)
                null -> null
                DriveCheck.MISSING -> stringResource(R.string.step_plug_in_waiting)
            }, subtitleColor = when (check) {
                DriveCheck.OK -> c.success
                DriveCheck.NOT_YOURS, DriveCheck.NEW_DRIVE -> c.danger
                else -> c.textSecondary
            })
            CardDivider()
            StepRow(if (check == DriveCheck.OK) Badge.ACTIVE else Badge.PENDING, 2, stringResource(R.string.step_press), null)
            CardDivider()
            StepRow(Badge.PENDING, 3, stringResource(R.string.step_wait), null)
        }

        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
            BigButton(stringResource(if (ui.canContinue) R.string.backup_continue else R.string.backup_now), onStart)
            when (run) {
                is RunState.Blocked -> run.issues.forEach { ProblemNotice(it.problem(), onAction, it) }
                is RunState.DriveProblem -> run.check.problem()?.let { ProblemNotice(it, onAction) }
                else -> when (check) {
                    DriveCheck.NOT_YOURS, DriveCheck.NEW_DRIVE -> ProblemNotice(check.problem()!!, onAction)
                    DriveCheck.OK -> Text(estimateLine(ui), style = MaterialTheme.typography.bodyLarge, color = c.textSecondary, textAlign = TextAlign.Center)
                    null -> {}
                    DriveCheck.MISSING -> Text(stringResource(R.string.estimate_plug_in), style = MaterialTheme.typography.bodyLarge, color = c.textSecondary, textAlign = TextAlign.Center)
                }
            }
            // Drive rotation: say which drive to use next. It never stops a backup to this drive.
            val swapTo = ui.swapTo
            val inUse = ui.driveInUse
            if (swapTo != null && inUse != null && run !is RunState.Blocked && run !is RunState.DriveProblem) {
                Notice(
                    NoticeKind.INFO, stringResource(R.string.swap_notice_text, driveName(swapTo), driveName(inUse)),
                    icon = CalmIcons.Usb, title = stringResource(R.string.swap_notice_title),
                )
            }
            // A problem whose button does something else (try again, use this drive) can still be closed.
            val problem = problemOf(run)
            if (problem != null && !problem.action.onlyCloses) {
                TextButton(onDismiss, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.action_close), style = MaterialTheme.typography.labelLarge, color = c.primary) }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Tile(stringResource(R.string.history_title), pluralStringResource(R.plurals.backups_count, ui.goodCount, ui.goodCount), onHistory, Modifier.weight(1f))
            Tile(
                stringResource(R.string.reminder_tile),
                reminderText(ui.settings.reminderEnabled, ui.settings.reminderWeeks, ui.settings.reminderDay), onSettings, Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun statusLine(ui: HomeUi): String {
    val days = ui.daysSince ?: return stringResource(R.string.status_never)
    val ago = when (days) {
        0L -> stringResource(R.string.ago_today)
        1L -> stringResource(R.string.ago_yesterday)
        else -> pluralStringResource(R.plurals.ago_days, days.toInt(), days.toInt())
    }
    return when (ui.light) {
        Light.GREEN -> stringResource(R.string.status_green, ago)
        Light.AMBER -> stringResource(R.string.status_amber, ago)
        Light.RED -> stringResource(R.string.status_red, ago)
    }
}

@Composable
private fun estimateLine(ui: HomeUi): String {
    val plan = ui.plan ?: return stringResource(if (ui.checkingPlan) R.string.estimate_checking else R.string.estimate_ready)
    if (plan.filesToCopy == 0) return stringResource(R.string.estimate_nothing_new)
    val seconds = TimeEstimator.estimateSeconds(plan.bytesToCopy, plan.filesToCopy)
    val files = pluralStringResource(R.plurals.new_files, plan.filesToCopy, plan.filesToCopy)
    return if (seconds < 60) stringResource(R.string.estimate_line_quick, files) else stringResource(R.string.estimate_line, duration(seconds), files)
}

@Composable
private fun StepRow(badge: Badge, number: Int, title: String, subtitle: String?, subtitleColor: androidx.compose.ui.graphics.Color = LocalCalm.current.textSecondary, dim: Boolean = false) {
    val c = LocalCalm.current
    // Not by colour alone: a step still to come has a lighter title, and screen readers hear each step's state.
    val state = stringResource(
        when (badge) {
            Badge.DONE -> R.string.step_state_done
            Badge.ACTIVE -> R.string.step_state_now
            Badge.PENDING -> R.string.step_state_later
            Badge.WARN, Badge.BAD -> R.string.step_state_problem
        },
    )
    Row(
        Modifier.fillMaxWidth().padding(vertical = 12.dp).semantics(mergeDescendants = true) { stateDescription = state },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        StatusBadge(badge, number = number)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                title, style = if (dim || badge == Badge.PENDING) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.titleMedium,
                color = if (badge == Badge.PENDING || dim) c.textSecondary else c.text,
            )
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.titleSmall.copy(letterSpacing = MaterialTheme.typography.bodySmall.letterSpacing), color = subtitleColor)
        }
    }
}

@Composable
private fun BigButton(label: String, onClick: () -> Unit) {
    val c = LocalCalm.current
    Box(Modifier.size(240.dp).clip(CircleShape).background(c.halo), contentAlignment = Alignment.Center) {
        Column(
            Modifier.size(216.dp).clip(CircleShape).background(c.primary).clickable(role = Role.Button, onClick = onClick),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        ) {
            Icon(CalmIcons.Download, null, tint = c.onPrimary, modifier = Modifier.size(50.dp))
            Text(label, style = MaterialTheme.typography.headlineSmall, color = c.onPrimary, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        }
    }
}

@Composable
private fun Tile(label: String, value: String, onClick: () -> Unit, modifier: Modifier) {
    val c = LocalCalm.current
    Column(
        modifier.heightIn(min = 64.dp).clip(RoundedCornerShape(16.dp)).background(c.card)
            .then(if (c.highContrast) Modifier.border(c.thinBorder, c.divider, RoundedCornerShape(16.dp)) else Modifier)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        Text(value, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun RunningView(p: Progress?, onStop: () -> Unit, checking: Boolean = false) {
    val c = LocalCalm.current
    CalmScreen(top = 36.dp, gap = 18.dp, bottom = {
        OutlinePill(stringResource(R.string.progress_stop), onStop)
        Text(stringResource(if (checking) R.string.check_stop_note else R.string.progress_stop_note), style = MaterialTheme.typography.bodySmall, color = c.textSecondary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
    }) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val title = when {
                p == null -> R.string.progress_preparing
                checking -> R.string.check_progress_title
                else -> R.string.progress_title
            }
            Text(stringResource(title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
            Text(stringResource(if (checking) R.string.check_progress_subtitle else R.string.progress_subtitle), style = MaterialTheme.typography.bodyLarge, color = c.textSecondary)
        }
        // The three steps belong to a backup; a check has none, and without the card its progress fits the screen.
        if (!checking) {
            CalmCard {
                StepRow(Badge.DONE, 1, stringResource(R.string.step_plug_in), null, dim = true)
                CardDivider()
                StepRow(Badge.DONE, 2, stringResource(R.string.step_press), null, dim = true)
                CardDivider()
                StepRow(Badge.ACTIVE, 3, stringResource(R.string.step_wait), null)
            }
        }
        Column(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val percent = ((p?.fraction ?: 0f) * 100).toInt()
            // Announced in steps of 10%: a live region that changes every percent keeps interrupting TalkBack.
            val ringLabel = stringResource(if (checking) R.string.check_percent_cd else R.string.progress_percent_cd, percent / 10 * 10)
            val locale = LocalConfiguration.current.locales[0]
            val percentText = remember(percent, locale) { NumberFormat.getPercentInstance(locale).format(percent / 100.0) }
            Box(Modifier.size(220.dp).semantics { contentDescription = ringLabel; liveRegion = LiveRegionMode.Polite }, contentAlignment = Alignment.Center) {
                val fraction = p?.fraction ?: 0f
                Canvas(Modifier.size(220.dp)) {
                    val stroke = 18.dp.toPx()
                    drawCircle(c.card, radius = size.minDimension / 2 - stroke / 2)
                    drawCircle(c.halo, radius = size.minDimension / 2 - stroke / 2, style = Stroke(stroke))
                    drawArc(c.primary, -90f, 360f * fraction, false, topLeft = androidx.compose.ui.geometry.Offset(stroke / 2, stroke / 2),
                        size = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke), style = Stroke(stroke, cap = StrokeCap.Round))
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (p == null) "…" else percentText, style = MaterialTheme.typography.displaySmall)
                    if (p != null) Text(pluralStringResource(R.plurals.progress_files, p.filesTotal, formatCount(p.filesDone), formatCount(p.filesTotal)), style = MaterialTheme.typography.bodyLarge, color = c.textSecondary)
                }
            }
            if (p != null) {
                Text(
                    p.secondsLeft?.let { if (it < 60) stringResource(R.string.progress_time_left_quick) else stringResource(R.string.progress_time_left, duration(it)) }
                        ?: stringResource(R.string.progress_estimating),
                    style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center,
                )
                p.currentName?.let { Text(stringResource(if (checking) R.string.check_current else R.string.progress_copying, it), style = MaterialTheme.typography.bodySmall, color = c.textSecondary, textAlign = TextAlign.Center) }
                Text(
                    if (checking) stringResource(R.string.check_details, size(p.bytesDone), size(p.bytesTotal))
                    else stringResource(R.string.progress_details, size(p.bytesDone), size(p.bytesTotal), p.alreadyOnDrive),
                    style = MaterialTheme.typography.bodySmall, color = c.textSecondary, textAlign = TextAlign.Center,
                )
            } else {
                Text(stringResource(R.string.progress_scanning), style = MaterialTheme.typography.bodyLarge, color = c.textSecondary, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun DoneView(r: RunState.Finished, verifyOn: Boolean, onFinish: () -> Unit, onAction: (HelpAction) -> Unit) {
    val c = LocalCalm.current
    val context = LocalContext.current
    val s = r.summary
    val (title, text) = endMessage(context, r)
    val kind = endKind(r)
    val badge = when (kind) {
        EndKind.DONE -> Badge.DONE
        EndKind.FAILED -> Badge.BAD
        else -> Badge.WARN
    }
    val problem = problemOf(r)
    // The eject notice sits with the Finish button, outside the scrolling part: it must never be cut off.
    val eject = kind == EndKind.DONE || kind == EndKind.PARTIAL
    CalmScreen(top = 56.dp, gap = 22.dp, bottom = {
        if (eject) EjectNotice()
        PrimaryPill(stringResource(R.string.action_finish), onFinish, height = 64.dp)
    }) {
        ResultHeader(badge, title, text)
        // The one action for the problem; "Finish" already closes the screen, so only an action that does more.
        if (problem != null && !problem.action.onlyCloses) OutlinePill(stringResource(problem.action.label), { onAction(problem.action) })
        if (s != null) {
            CalmCard(padding = 18.dp) {
                SummaryRow(stringResource(R.string.done_copied), formatCount(s.copied))
                if (s.copied > 0) {
                    CardDivider()
                    when {
                        !verifyOn -> SummaryRow(stringResource(R.string.done_checked), stringResource(R.string.done_checked_off))
                        s.verified == s.copied -> SummaryRow(
                            stringResource(R.string.done_checked), pluralStringResource(R.plurals.done_checked_all, s.copied, s.copied), c.success, CalmIcons.Check,
                        )
                        else -> SummaryRow(stringResource(R.string.done_checked), stringResource(R.string.done_checked_some, formatCount(s.verified), formatCount(s.copied)), c.warning, CalmIcons.Alert)
                    }
                }
                s.exports.forEach { (kind, outcome) ->
                    CardDivider()
                    val label = stringResource(if (kind == ExportKind.CONTACTS) R.string.done_contacts else R.string.done_calendar)
                    when (outcome) {
                        is ExportOutcome.Written -> SummaryRow(label, stringResource(R.string.done_export_saved), c.success, CalmIcons.Check)
                        ExportOutcome.Unchanged -> SummaryRow(label, stringResource(R.string.done_export_unchanged), c.success, CalmIcons.Check)
                        is ExportOutcome.Failed -> SummaryRow(label, stringResource(R.string.done_export_failed), c.warning, CalmIcons.Alert)
                    }
                }
                CardDivider()
                val problems = s.failed.size + s.skippedTooLarge
                SummaryRow(
                    stringResource(R.string.done_problems),
                    if (problems == 0) stringResource(R.string.done_problems_none) else formatCount(problems),
                    if (problems == 0) c.success else c.warning,
                    if (problems == 0) CalmIcons.Check else CalmIcons.Alert,
                )
                CardDivider()
                SummaryRow(stringResource(R.string.done_took), duration(r.durationMs / 1000))
            }
        }
        // Contacts or calendar not saved because the phone no longer allows reading them: one place to fix it.
        val refused = s?.exports.orEmpty().filterValues { it is ExportOutcome.Failed && it.noPermission }.keys.firstOrNull()
        if (refused != null) {
            Notice(
                NoticeKind.WARN,
                stringResource(if (refused == ExportKind.CONTACTS) R.string.settings_contacts_refused else R.string.settings_calendar_refused),
                action = stringResource(R.string.settings_open_phone_settings) to { openAppSettings(context) },
            )
        }
        r.warnings.forEach { ProblemNotice(it.problem(), null, it) }
    }
}

@Composable
private fun CheckedView(r: RunState.Checked, onFinish: () -> Unit, onAction: (HelpAction) -> Unit, onBackUp: () -> Unit) {
    val c = LocalCalm.current
    val s = r.summary
    val badge = when {
        s == null -> Badge.BAD
        s.allSafe -> Badge.DONE
        else -> Badge.WARN
    }
    val (title, text) = checkMessage(LocalContext.current, s, r.problem)
    val problem = problemOf(r)
    val eject = s != null && s.outcome != RunOutcome.DRIVE_LOST
    CalmScreen(top = 56.dp, gap = 22.dp, bottom = {
        if (eject) EjectNotice()
        PrimaryPill(stringResource(R.string.action_finish), onFinish, height = 64.dp)
    }) {
        ResultHeader(badge, title, text)
        when {
            // Damaged copies are copied again by the next backup: offer it right away.
            s != null && s.damaged.isNotEmpty() -> OutlinePill(stringResource(R.string.backup_now), onBackUp)
            problem != null && !problem.action.onlyCloses -> OutlinePill(stringResource(R.string.check_again), { onAction(problem.action) })
        }
        if (s != null && s.checked > 0) {
            CalmCard(padding = 18.dp) {
                SummaryRow(stringResource(R.string.check_safe), formatCount(s.safe), c.success, CalmIcons.Check)
                CardDivider()
                val problems = s.damaged.size + s.unreadable.size
                SummaryRow(
                    stringResource(R.string.check_problems),
                    if (problems == 0) stringResource(R.string.done_problems_none) else formatCount(problems),
                    if (problems == 0) c.success else c.warning,
                    if (problems == 0) null else CalmIcons.Alert,
                )
                CardDivider()
                SummaryRow(stringResource(R.string.done_took), duration(r.durationMs / 1000))
            }
        }
    }
}

/** The big round badge with the result's title and one sentence. */
@Composable
private fun ResultHeader(badge: Badge, title: String, subtitle: String) {
    val c = LocalCalm.current
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
        val bg = when (badge) {
            Badge.DONE -> c.primary
            Badge.WARN -> c.warning
            else -> c.danger
        }
        Box(Modifier.size(196.dp).clip(CircleShape).background(if (badge == Badge.DONE) c.halo else c.muted), contentAlignment = Alignment.Center) {
            Box(Modifier.size(168.dp).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
                Icon(
                    when (badge) {
                        Badge.DONE -> CalmIcons.Check
                        Badge.WARN -> CalmIcons.Alert
                        else -> CalmIcons.Cross
                    },
                    null, tint = c.onPrimary, modifier = Modifier.size(92.dp),
                )
            }
        }
        Text(title, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite })
        Text(subtitle, style = MaterialTheme.typography.titleLarge.copy(fontWeight = MaterialTheme.typography.bodyLarge.fontWeight), color = c.textSecondary, textAlign = TextAlign.Center)
    }
}

@Composable
private fun EjectNotice() {
    val context = LocalContext.current
    Notice(
        NoticeKind.WARN, stringResource(R.string.done_eject), icon = CalmIcons.Usb,
        action = stringResource(R.string.done_eject_how) to {
            runCatching { context.startActivity(Intent(AndroidSettings.ACTION_INTERNAL_STORAGE_SETTINGS)) }
        },
    )
}

@Composable
private fun SummaryRow(
    label: String,
    value: String,
    valueColor: androidx.compose.ui.graphics.Color = LocalCalm.current.text,
    // A colour is never the only cue: a coloured value that means "good" or "look at this" gets an icon too.
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
) {
    Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge, color = LocalCalm.current.textSecondary, modifier = Modifier.weight(1f, fill = false))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (icon != null) Icon(icon, null, tint = valueColor, modifier = Modifier.size(20.dp))
            Text(value, style = MaterialTheme.typography.titleMedium, color = valueColor)
        }
    }
}

@Preview(widthDp = 380, heightDp = 800)
@Composable
private fun RunningPreview(@PreviewParameter(PreviewVariants::class) variant: PreviewVariant) = PreviewFrame(variant) {
    RunningView(Progress(120, 900L shl 20, 46, 350L shl 20, 2_300, "IMG_2041.jpg", 240), {})
}

@Preview(widthDp = 380, heightDp = 800)
@Composable
private fun DonePreview(@PreviewParameter(PreviewVariants::class) variant: PreviewVariant) = PreviewFrame(variant) {
    DoneView(
        RunState.Finished(
            RunSummary(
                RunOutcome.DONE, 86, 412L shl 20, 2_300, emptyList(), 0, 86,
                mapOf(ExportKind.CONTACTS to ExportOutcome.Written("c.vcf"), ExportKind.CALENDAR to ExportOutcome.Unchanged),
            ),
            254_000, emptyList(),
        ),
        true, {}, {},
    )
}

@Preview(widthDp = 380, heightDp = 800)
@Composable
private fun DonePartialPreview() = PreviewFrame(PreviewVariant.LIGHT) {
    DoneView(RunState.Finished(RunSummary(RunOutcome.DONE, 80, 400L shl 20, 2_300, listOf("DCIM/a.jpg"), 1, 79), 254_000, emptyList()), true, {}, {})
}

@Preview(widthDp = 380, heightDp = 800)
@Composable
private fun DoneFullPreview() = PreviewFrame(PreviewVariant.LIGHT) {
    DoneView(RunState.Finished(RunSummary(RunOutcome.DRIVE_FULL, 40, 200L shl 20, 2_300, listOf("DCIM/a.jpg"), 0, 40), 254_000, emptyList()), true, {}, {})
}

@Preview(widthDp = 380, heightDp = 800)
@Composable
private fun CheckingPreview() = PreviewFrame(PreviewVariant.LIGHT) {
    RunningView(Progress(1_240, 6L shl 30, 410, 2L shl 30, 0, "IMG_2041.jpg", 300), {}, checking = true)
}

@Preview(widthDp = 380, heightDp = 800)
@Composable
private fun CheckedPreview(@PreviewParameter(PreviewVariants::class) variant: PreviewVariant) = PreviewFrame(variant) {
    CheckedView(RunState.Checked(CheckSummary(RunOutcome.DONE, 1_240, 1_240, emptyList(), emptyList()), 312_000), {}, {}, {})
}

@Preview(widthDp = 380, heightDp = 800)
@Composable
private fun CheckedProblemsPreview() = PreviewFrame(PreviewVariant.LIGHT) {
    CheckedView(RunState.Checked(CheckSummary(RunOutcome.DONE, 1_240, 1_237, listOf("a", "b"), listOf("c")), 312_000), {}, {}, {})
}

