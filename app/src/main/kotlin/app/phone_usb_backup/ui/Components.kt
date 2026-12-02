package app.phone_usb_backup.ui

import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.phone_usb_backup.R
import app.phone_usb_backup.ui.theme.CalmIcons
import app.phone_usb_backup.ui.theme.LocalCalm

/** A scrolling screen on the paper background, with the design's 24dp side padding. */
@Composable
fun CalmScreen(
    modifier: Modifier = Modifier,
    top: Dp = 28.dp,
    gap: Dp = 16.dp,
    bottom: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxSize().safeDrawingPadding()) {
        val scroll = rememberScrollState()
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(start = 24.dp, end = 24.dp, top = top, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(gap),
            content = content,
        )
        if (bottom != null) {
            // More content below the fixed buttons (large text, small screen): a line shows it is cut off, not ended.
            if (scroll.canScrollForward) {
                Box(Modifier.fillMaxWidth().height(LocalCalm.current.thinBorder).background(LocalCalm.current.outline))
            }
            Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = bottom)
        }
    }
}

@Composable
fun CalmCard(
    modifier: Modifier = Modifier,
    muted: Boolean = false,
    padding: Dp = 16.dp,
    /** Settings panels have a 1dp `outlineVariant` border (docs/APP_STANDARDS.md). */
    outlined: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = LocalCalm.current
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier.fillMaxWidth().clip(shape).background(if (muted) c.muted else c.card)
            .then(if (outlined || c.highContrast) Modifier.border(c.thinBorder, MaterialTheme.colorScheme.outlineVariant, shape) else Modifier)
            .padding(horizontal = padding, vertical = 4.dp),
        content = content,
    )
}

@Composable
fun CardDivider(muted: Boolean = false) {
    val c = LocalCalm.current
    HorizontalDivider(thickness = 1.dp, color = if (muted) c.mutedDivider else c.divider)
}

@Composable
fun ScreenTitle(title: String, subtitle: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyLarge, color = LocalCalm.current.textSecondary)
    }
}

@Composable
fun BackLink(onBack: () -> Unit) {
    val c = LocalCalm.current
    Row(
        Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onBack).padding(end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(CalmIcons.Back, null, tint = c.primary, modifier = Modifier.size(22.dp))
        Text(stringResource(R.string.action_back), style = MaterialTheme.typography.titleMedium, color = c.primary)
    }
}

@Composable
fun SectionLabel(text: String, locked: Boolean = false) {
    val c = LocalCalm.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
        if (locked) Icon(CalmIcons.Lock, null, tint = c.textSecondary, modifier = Modifier.size(18.dp))
        Text(text.uppercase(), style = MaterialTheme.typography.titleSmall, color = c.textSecondary, modifier = Modifier.semantics { heading() })
    }
}

@Composable
fun PrimaryPill(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, height: Dp = 56.dp, enabled: Boolean = true) {
    val c = LocalCalm.current
    Button(
        onClick, modifier.fillMaxWidth().heightIn(min = height), enabled = enabled, shape = CircleShape,
        colors = ButtonDefaults.buttonColors(containerColor = c.primary, contentColor = c.onPrimary),
    ) {
        Text(text, style = if (height > 56.dp) MaterialTheme.typography.titleLarge else MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
    }
}

@Composable
fun OutlinePill(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = LocalCalm.current
    OutlinedButton(
        onClick, modifier.fillMaxWidth().heightIn(min = 56.dp), shape = CircleShape, border = BorderStroke(2.dp, c.outline),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = c.text),
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
    }
}

@Composable
fun LinkText(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    TextButton(onClick, modifier.heightIn(min = 48.dp)) {
        Text(text, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold), color = LocalCalm.current.primary)
    }
}

enum class Badge { DONE, WARN, BAD, ACTIVE, PENDING }

/** A round status mark. Never colour alone: each kind has its own icon or number. */
@Composable
fun StatusBadge(kind: Badge, size: Dp = 40.dp, number: Int? = null) {
    val c = LocalCalm.current
    val (bg, fg) = when (kind) {
        Badge.DONE -> c.successBg to c.success
        Badge.WARN -> c.warningIconBg to c.warning
        Badge.BAD -> c.dangerBg to c.danger
        Badge.ACTIVE -> c.primary to c.onPrimary
        Badge.PENDING -> c.chip to c.textSecondary
    }
    Box(Modifier.size(size).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
        when {
            number != null && (kind == Badge.ACTIVE || kind == Badge.PENDING) ->
                Text(number.toString(), style = MaterialTheme.typography.titleMedium, color = fg)
            else -> Icon(
                when (kind) {
                    Badge.WARN -> CalmIcons.Alert
                    Badge.BAD -> CalmIcons.Cross
                    else -> CalmIcons.Check
                },
                null, tint = fg, modifier = Modifier.size(size * 0.55f),
            )
        }
    }
}

enum class NoticeKind { WARN, BAD, INFO, GOOD }

/** A coloured card with an icon and one plain sentence, optionally with an action. */
@Composable
fun Notice(kind: NoticeKind, text: String, icon: ImageVector? = null, title: String? = null, action: Pair<String, () -> Unit>? = null) {
    val c = LocalCalm.current
    val (bg, fg) = when (kind) {
        NoticeKind.WARN -> c.warningBg to c.warning
        NoticeKind.BAD -> c.dangerBg to c.danger
        NoticeKind.INFO -> c.muted to c.textSecondary
        NoticeKind.GOOD -> c.halo to c.success
    }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(bg).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
            val mark = when (kind) {
                NoticeKind.BAD -> CalmIcons.Cross
                NoticeKind.GOOD -> CalmIcons.Check
                else -> CalmIcons.Alert
            }
            Icon(icon ?: mark, null, tint = fg, modifier = Modifier.size(26.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (title != null) Text(title, style = MaterialTheme.typography.titleMedium, color = c.text)
                Text(text, style = MaterialTheme.typography.bodyLarge, color = c.text)
            }
        }
        if (action != null) {
            OutlinedButton(
                action.second, Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = CircleShape,
                border = BorderStroke(2.dp, fg), colors = ButtonDefaults.outlinedButtonColors(contentColor = c.text),
            ) { Text(action.first, style = MaterialTheme.typography.labelLarge) }
        }
    }
}

/** A row with a title on the left and a value (and optional chevron or lock) on the right. */
@Composable
fun ValueRow(title: String, value: String?, onClick: (() -> Unit)?, locked: Boolean = false, subtitle: String? = null) {
    val c = LocalCalm.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        }
        if (value != null) Text(value, style = MaterialTheme.typography.bodyMedium, color = c.textSecondary, textAlign = TextAlign.End)
        if (locked) Icon(CalmIcons.Lock, stringResource(R.string.locked), tint = c.textSecondary, modifier = Modifier.size(18.dp))
        else if (onClick != null) Icon(CalmIcons.Chevron, null, tint = c.textSecondary, modifier = Modifier.size(18.dp))
    }
}

@Composable
fun SwitchRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit, subtitle: String? = null) {
    val c = LocalCalm.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(checked, role = Role.Switch, onValueChange = onChange).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        }
        Switch(
            checked, null,
            colors = SwitchDefaults.colors(checkedTrackColor = c.primary, checkedThumbColor = c.onPrimary, uncheckedTrackColor = c.chip),
        )
    }
}

@Composable
fun RadioRow(title: String, selected: Boolean, onClick: () -> Unit, subtitle: String? = null) {
    val c = LocalCalm.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).selectable(selected, role = Role.RadioButton, onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        }
        RadioButton(selected, null)
    }
}

/** One action in a list of actions (a menu): a button, not a choice, so it has no radio mark. */
@Composable
fun ActionRow(title: String, onClick: () -> Unit, subtitle: String? = null) {
    val c = LocalCalm.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button, onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold), color = c.primary)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        }
        Icon(CalmIcons.Chevron, null, tint = c.textSecondary, modifier = Modifier.size(22.dp))
    }
}

/** A setting with 2-3 short options: its name, then one row of [ChoicePills] (docs/APP_STANDARDS.md). */
@Composable
fun LabelledPills(title: String, options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        ChoicePills(options, selected, onSelect)
    }
}

/**
 * One row of equal-width pills for 2-3 short options (text size), as docs/APP_STANDARDS.md asks: min height 52dp,
 * 16dp corners; selected = `secondaryContainer` fill with `primary` border and bold text, so not colour alone.
 */
@Composable
fun ChoicePills(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    Row(modifier.fillMaxWidth().padding(vertical = 12.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                Modifier.weight(1f).heightIn(min = 52.dp).clip(shape)
                    .background(if (on) scheme.secondaryContainer else Color.Transparent)
                    .border(if (on) 2.dp else LocalCalm.current.thinBorder, if (on) scheme.primary else scheme.outlineVariant, shape)
                    .selectable(on, role = Role.RadioButton) { onSelect(i) }.padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = if (on) FontWeight.Bold else FontWeight.Normal),
                    color = if (on) scheme.primary else scheme.onSurface,
                )
            }
        }
    }
}

@Composable
fun RowScope.Grow() = Spacer(Modifier.weight(1f))
