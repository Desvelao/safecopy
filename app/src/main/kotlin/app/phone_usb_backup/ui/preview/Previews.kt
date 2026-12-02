package app.phone_usb_backup.ui.preview

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import androidx.compose.ui.unit.dp
import app.phone_usb_backup.core.settings.ThemeMode
import app.phone_usb_backup.ui.Badge
import app.phone_usb_backup.ui.CalmCard
import app.phone_usb_backup.ui.CardDivider
import app.phone_usb_backup.ui.LabelledPills
import app.phone_usb_backup.ui.Notice
import app.phone_usb_backup.ui.NoticeKind
import app.phone_usb_backup.ui.PrimaryPill
import app.phone_usb_backup.ui.ScreenTitle
import app.phone_usb_backup.ui.StatusBadge
import app.phone_usb_backup.ui.SwitchRow
import app.phone_usb_backup.ui.ValueRow
import app.phone_usb_backup.ui.theme.AppTheme

/** The looks every screen must work in: light, dark, the Large text option and high contrast (light and dark). */
enum class PreviewVariant(val mode: ThemeMode, val largeText: Boolean, val highContrast: Boolean = false) {
    LIGHT(ThemeMode.LIGHT, false),
    DARK(ThemeMode.DARK, false),
    LARGE_TEXT(ThemeMode.LIGHT, true),
    HIGH_CONTRAST(ThemeMode.LIGHT, false, true),
    HIGH_CONTRAST_DARK(ThemeMode.DARK, false, true),
}

class PreviewVariants : PreviewParameterProvider<PreviewVariant> {
    override val values = PreviewVariant.entries.asSequence()
}

/** Wraps a preview in the app theme and background. Previews use plain text, not app strings, on purpose. */
@Composable
fun PreviewFrame(variant: PreviewVariant, content: @Composable () -> Unit) {
    AppTheme(variant.mode, variant.largeText, variant.highContrast) {
        Surface(color = MaterialTheme.colorScheme.background) { content() }
    }
}

@Preview(widthDp = 380)
@Composable
private fun ComponentsPreview(@PreviewParameter(PreviewVariants::class) variant: PreviewVariant) = PreviewFrame(variant) {
    Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        ScreenTitle("Settings", "Changes apply straight away")
        CalmCard(outlined = true) {
            LabelledPills("Text size", listOf("Normal", "Large"), 1) {}
            CardDivider()
            SwitchRow("Sound when done", true, {})
            CardDivider()
            ValueRow("Reminder day", "Sunday", {})
            CardDivider()
            ValueRow("Theme", "System", {})
            CardDivider()
            ValueRow("Language", "System default", {})
        }
        CalmCard(muted = true, outlined = true) { ValueRow("Folders", "4 folders", {}, locked = true) }
        Notice(NoticeKind.WARN, "Battery is low. Plug in the charger if you can.")
        Notice(NoticeKind.INFO, "WhatsApp chats cannot be backed up. Their photos and videos can.")
        StatusBadge(Badge.DONE)
        PrimaryPill("Back up now", {})
    }
}
