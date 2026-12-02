package app.phone_usb_backup.backup

import android.content.Context
import androidx.annotation.StringRes
import app.phone_usb_backup.R
import app.phone_usb_backup.core.DriveCheck
import app.phone_usb_backup.core.HelpAction
import app.phone_usb_backup.core.Issue
import app.phone_usb_backup.core.Problem
import app.phone_usb_backup.core.Problems
import app.phone_usb_backup.core.RunOutcome
import app.phone_usb_backup.core.Severity
import app.phone_usb_backup.ui.formatSize

/** A problem in plain words: an optional title and one sentence. */
data class ProblemText(val title: String?, val text: String)

/**
 * Problems of a backup that did finish: most files are on the drive, so the title stays "Almost done" and only the
 * sentence says what went wrong.
 */
val Problem.isPartial: Boolean
    get() = this == Problem.FOLDERS_UNREADABLE || this == Problem.COPIES_MISMATCH ||
        this == Problem.FILES_NOT_COPIED || this == Problem.TOO_LARGE_FOR_DRIVE

/** Actions with nothing to open or run: the button only closes the message. */
val HelpAction.onlyCloses: Boolean
    get() = this == HelpAction.CHARGE || this == HelpAction.ASK_HELPER || this == HelpAction.CONTINUE_LATER

/** The label of the one button for [HelpAction]. */
@get:StringRes
val HelpAction.label: Int
    get() = when (this) {
        HelpAction.TRY_AGAIN -> R.string.action_try_again
        HelpAction.OPEN_FILE_ACCESS -> R.string.setup_files_button
        HelpAction.USE_THIS_DRIVE -> R.string.drive_use_this
        HelpAction.ENTER_PASSWORD -> R.string.key_enter_password
        HelpAction.CHARGE, HelpAction.ASK_HELPER, HelpAction.CONTINUE_LATER -> R.string.action_ok
    }

/**
 * The words for [p]: the single table of what each problem is called and the one sentence about it. [issue] gives the
 * numbers for the problems found by the checks before a run (space, battery, files too large).
 */
fun problemText(context: Context, p: Problem, issue: Issue? = null): ProblemText {
    fun s(@StringRes id: Int) = context.getString(id)
    return when (p) {
        Problem.DRIVE_MISSING -> ProblemText(s(R.string.drive_missing_title), s(R.string.drive_missing_text))
        Problem.NOT_YOUR_DRIVE -> ProblemText(s(R.string.drive_not_yours_title), s(R.string.drive_not_yours_text))
        Problem.NEW_DRIVE -> ProblemText(s(R.string.problem_new_drive_title), s(R.string.problem_new_drive_text))
        Problem.DRIVE_LOST -> ProblemText(s(R.string.done_lost_title), s(R.string.done_lost_text))
        Problem.DRIVE_FULL -> ProblemText(s(R.string.issue_space_title), s(R.string.problem_drive_full_text))
        Problem.DRIVE_READ_ONLY -> ProblemText(s(R.string.problem_read_only_title), s(R.string.problem_read_only_text))
        Problem.NOT_ENOUGH_SPACE -> ProblemText(
            s(R.string.issue_space_title),
            (issue as? Issue.NotEnoughSpace)?.let {
                context.getString(R.string.issue_space, formatSize(context, it.needBytes), formatSize(context, it.freeBytes))
            } ?: s(R.string.problem_drive_full_text),
        )
        Problem.BATTERY_TOO_LOW -> ProblemText(
            s(R.string.issue_battery_title),
            context.getString(R.string.issue_battery_block, (issue as? Issue.BatteryTooLow)?.percent ?: 0),
        )
        Problem.BATTERY_LOW -> ProblemText(null, context.getString(R.string.issue_battery_warn, (issue as? Issue.BatteryLow)?.percent ?: 0))
        Problem.KEY_NEEDED -> ProblemText(s(R.string.problem_key_needed_title), s(R.string.problem_key_needed_text))
        Problem.NO_FILE_ACCESS -> ProblemText(s(R.string.problem_no_access_title), s(R.string.problem_no_access_text))
        Problem.FOLDERS_UNREADABLE -> ProblemText(s(R.string.done_partial_title), s(R.string.problem_folders_unreadable_text))
        Problem.COPIES_MISMATCH -> ProblemText(s(R.string.done_partial_title), s(R.string.problem_mismatch_text))
        Problem.FILES_NOT_COPIED -> ProblemText(s(R.string.done_partial_title), s(R.string.problem_not_copied_text))
        Problem.TOO_LARGE_FOR_DRIVE -> ProblemText(
            if (issue == null) s(R.string.done_partial_title) else null,
            (issue as? Issue.TooLargeForDrive)?.let {
                context.resources.getQuantityString(R.plurals.issue_too_large, it.files.size, it.files.size, it.files.take(3).joinToString(", ") { f -> f.name })
            } ?: s(R.string.problem_too_large_text),
        )
        Problem.TIME_LIMIT -> ProblemText(s(R.string.done_stopped_title), s(R.string.paused_time_limit_text))
        Problem.START_REFUSED -> ProblemText(s(R.string.done_failed_title), s(R.string.problem_start_refused_text))
        Problem.INTERRUPTED -> ProblemText(s(R.string.problem_interrupted_title), s(R.string.problem_interrupted_text))
        Problem.UNKNOWN -> ProblemText(s(R.string.done_failed_title), s(R.string.done_failed_text))
    }
}

/** The problem found by the checks before a run, for [issue]. */
fun Issue.problem(): Problem = when (this) {
    is Issue.NotEnoughSpace -> Problem.NOT_ENOUGH_SPACE
    is Issue.BatteryTooLow -> Problem.BATTERY_TOO_LOW
    is Issue.BatteryLow -> Problem.BATTERY_LOW
    is Issue.TooLargeForDrive -> Problem.TOO_LARGE_FOR_DRIVE
}

fun DriveCheck.problem(): Problem? = when (this) {
    DriveCheck.OK -> null
    DriveCheck.MISSING -> Problem.DRIVE_MISSING
    DriveCheck.NOT_YOURS -> Problem.NOT_YOUR_DRIVE
    DriveCheck.NEW_DRIVE -> Problem.NEW_DRIVE
}

/** The main problem of a run state, or null when there is none (still running, or it went fine). */
fun problemOf(state: RunState): Problem? = when (state) {
    is RunState.Blocked -> state.issues.firstOrNull { it.severity == Severity.BLOCK }?.problem()
    is RunState.DriveProblem -> state.check.problem()
    is RunState.Finished -> state.problem ?: state.summary?.let(Problems::of) ?: if (state.summary == null) Problem.UNKNOWN else null
    is RunState.Checked -> state.problem ?: when {
        state.summary == null -> Problem.UNKNOWN
        state.summary.outcome == RunOutcome.DRIVE_LOST -> Problem.DRIVE_LOST
        else -> null
    }
    else -> null
}
