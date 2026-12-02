package app.phone_usb_backup.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.phone_usb_backup.R
import app.phone_usb_backup.backup.label
import app.phone_usb_backup.backup.problemText
import app.phone_usb_backup.core.HelpAction
import app.phone_usb_backup.core.Issue
import app.phone_usb_backup.core.Problem
import app.phone_usb_backup.ui.theme.CalmIcons

/**
 * A problem as one sentence (with a short title) and its one action button. [issue] gives the numbers of a problem
 * found by the checks before a run. Without [onAction] the notice only informs (the screen has its own button).
 */
@Composable
fun ProblemNotice(problem: Problem, onAction: ((HelpAction) -> Unit)?, issue: Issue? = null) {
    val text = problemText(LocalContext.current, problem, issue)
    val kind = when (problem) {
        Problem.DRIVE_MISSING, Problem.DRIVE_LOST, Problem.BATTERY_LOW, Problem.TOO_LARGE_FOR_DRIVE, Problem.TIME_LIMIT -> NoticeKind.WARN
        else -> NoticeKind.BAD
    }
    val icon = when (problem) {
        Problem.DRIVE_MISSING, Problem.DRIVE_LOST, Problem.NEW_DRIVE -> CalmIcons.Usb
        else -> null
    }
    Notice(
        kind, text.text, icon = icon, title = text.title,
        // "Use this drive instead" reads oddly when no drive was chosen yet.
        action = onAction?.let { act ->
            stringResource(if (problem == Problem.NEW_DRIVE) R.string.problem_new_drive_action else problem.action.label) to { act(problem.action) }
        },
    )
}
