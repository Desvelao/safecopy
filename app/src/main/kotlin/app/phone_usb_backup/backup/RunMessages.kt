package app.phone_usb_backup.backup

import android.content.Context
import app.phone_usb_backup.R
import app.phone_usb_backup.core.CheckSummary
import app.phone_usb_backup.core.Problem
import app.phone_usb_backup.core.RunOutcome
import app.phone_usb_backup.core.Severity

/** How a backup ended, for the result badge. */
enum class EndKind { DONE, PARTIAL, STOPPED, FAILED }

fun endKind(r: RunState.Finished): EndKind {
    val s = r.summary
    val p = problemOf(r)
    return when {
        p == null && s?.outcome == RunOutcome.CANCELLED -> EndKind.STOPPED
        p == null -> EndKind.DONE
        p.isPartial -> EndKind.PARTIAL
        p == Problem.TIME_LIMIT || p == Problem.DRIVE_LOST || p == Problem.INTERRUPTED -> EndKind.STOPPED
        else -> EndKind.FAILED
    }
}

/**
 * How a backup ended, in plain words: shared by the done screen, the result notification and the spoken result. A
 * problem gets its one sentence from [problemText].
 */
fun endMessage(context: Context, r: RunState.Finished): Pair<String, String> {
    val p = problemOf(r)
    return when {
        p != null -> problemText(context, p).let { (it.title ?: context.getString(R.string.done_partial_title)) to it.text }
        r.summary?.outcome == RunOutcome.CANCELLED -> context.getString(R.string.done_stopped_title) to context.getString(R.string.done_stopped_text)
        else -> context.getString(R.string.done_title) to context.getString(R.string.done_text)
    }
}

/** How a check of the whole backup ended, in plain words: shared by the result screen and the notification. */
fun checkMessage(context: Context, s: CheckSummary?, problem: Problem? = null): Pair<String, String> {
    val r = context.resources
    fun count(n: Int) = java.text.NumberFormat.getIntegerInstance(r.configuration.locales[0]).format(n)
    return when {
        problem == Problem.START_REFUSED || problem == Problem.INTERRUPTED -> problemText(context, problem).let { it.title.orEmpty() to it.text }
        s == null && problem == Problem.DRIVE_LOST -> context.getString(R.string.done_lost_title) to context.getString(R.string.check_lost_text)
        // A known reason (drive full or locked, key needed) says what to do; an unknown one keeps the general text.
        s == null && problem != null && problem != Problem.UNKNOWN -> problemText(context, problem).let { (it.title ?: context.getString(R.string.done_failed_title)) to it.text }
        s == null -> context.getString(R.string.done_failed_title) to context.getString(R.string.check_failed_text)
        s.outcome == RunOutcome.DRIVE_LOST -> context.getString(R.string.done_lost_title) to context.getString(R.string.check_lost_text)
        s.outcome == RunOutcome.CANCELLED -> context.getString(R.string.check_stopped_title) to context.getString(R.string.check_stopped_text)
        s.checked == 0 -> context.getString(R.string.check_safe_title) to context.getString(R.string.check_empty_text)
        s.allSafe -> context.getString(R.string.check_safe_title) to r.getQuantityString(R.plurals.check_safe_text, s.safe, count(s.safe))
        else -> context.getString(R.string.check_problems_title) to listOfNotNull(
            s.damaged.size.takeIf { it > 0 }?.let { r.getQuantityString(R.plurals.check_damaged_text, it, count(it)) },
            s.unreadable.size.takeIf { it > 0 }?.let { r.getQuantityString(R.plurals.check_unreadable_text, it, count(it)) },
        ).joinToString(" ")
    }
}

/** Title and text for a notification (or the spoken result) about how a run ended, or null while it is still going. */
/** A result the person should hear about (stopped, failed, files left out, damaged copies), not just see. */
fun needsAttention(state: RunState): Boolean = when (state) {
    is RunState.Finished -> endKind(state) != EndKind.DONE
    is RunState.Checked -> state.summary?.allSafe != true
    is RunState.DriveProblem, is RunState.Blocked -> true
    else -> false
}

fun resultMessage(context: Context, state: RunState): Pair<String, String>? = when (state) {
    is RunState.Finished -> {
        val (title, text) = endMessage(context, state)
        // Copied: the person most needs to know the drive can now be ejected and unplugged.
        val kind = endKind(state)
        val eject = if (kind == EndKind.DONE || kind == EndKind.PARTIAL) " " + context.getString(R.string.done_eject) else ""
        title to text + eject
    }
    is RunState.Checked -> checkMessage(context, state.summary, state.problem)
    is RunState.DriveProblem, is RunState.Blocked -> problemOf(state)?.let { p ->
        val issue = (state as? RunState.Blocked)?.issues?.firstOrNull { it.severity == Severity.BLOCK }
        problemText(context, p, issue).let { it.title.orEmpty() to it.text }
    }
    else -> null
}
