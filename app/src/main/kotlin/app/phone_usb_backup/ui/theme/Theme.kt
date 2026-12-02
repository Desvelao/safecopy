package app.phone_usb_backup.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.phone_usb_backup.R
import app.phone_usb_backup.core.settings.ThemeMode

/** The "Calm" palette: warm paper background, white cards, one deep green. */
@Immutable
data class CalmColors(
    val background: Color,
    val card: Color,
    val muted: Color,
    val chip: Color,
    val divider: Color,
    val mutedDivider: Color,
    val text: Color,
    val textSecondary: Color,
    val primary: Color,
    val onPrimary: Color,
    val halo: Color,
    val success: Color,
    val successBg: Color,
    val warning: Color,
    val warningBg: Color,
    val warningIconBg: Color,
    val danger: Color,
    val dangerBg: Color,
    val outline: Color,
    /** High contrast: stronger colours, and every card and thin border drawn thicker. */
    val highContrast: Boolean = false,
) {
    /** Width of the thin borders (cards, unselected pills): thicker in high contrast. */
    val thinBorder: Dp get() = if (highContrast) 2.dp else 1.dp
}

val LightCalm = CalmColors(
    background = Color(0xFFF5F2EA), card = Color(0xFFFFFFFF), muted = Color(0xFFEFEBE1), chip = Color(0xFFEAE5D8),
    divider = Color(0xFFECE8DE), mutedDivider = Color(0xFFE0DACB), text = Color(0xFF22261F), textSecondary = Color(0xFF4E5549),
    primary = Color(0xFF2F6B4F), onPrimary = Color(0xFFFFFFFF), halo = Color(0xFFDDE8DF),
    success = Color(0xFF1F7A45), successBg = Color(0xFFDCEFE2),
    warning = Color(0xFF7A5300), warningBg = Color(0xFFFFF6E0), warningIconBg = Color(0xFFFCE9C6),
    danger = Color(0xFF9B2C1F), dangerBg = Color(0xFFFBE4DF), outline = Color(0xFFC9C2B2),
)

val DarkCalm = CalmColors(
    background = Color(0xFF1A1D18), card = Color(0xFF24281F), muted = Color(0xFF2E3329), chip = Color(0xFF2E3329),
    divider = Color(0xFF3A3F35), mutedDivider = Color(0xFF41473B), text = Color(0xFFECEAE2), textSecondary = Color(0xFFB8BDB0),
    primary = Color(0xFF6FB08E), onPrimary = Color(0xFF0F2419), halo = Color(0xFF2A4136),
    success = Color(0xFF7CC99A), successBg = Color(0xFF1F3A2A),
    warning = Color(0xFFF0C46A), warningBg = Color(0xFF3A3020), warningIconBg = Color(0xFF4A3B1E),
    danger = Color(0xFFF2A496), dangerBg = Color(0xFF45241F), outline = Color(0xFF5A5F52),
)

/**
 * High contrast (light): near-black text on white and light grey, a darker green and darker status colours, so text
 * and status colours reach at least 7:1 (WCAG AAA); dividers and outlines are dark enough to see.
 */
val HighContrastLight = CalmColors(
    background = Color(0xFFF0F0F0), card = Color(0xFFFFFFFF), muted = Color(0xFFE6E6E6), chip = Color(0xFFE0E0E0),
    divider = Color(0xFF6B6B6B), mutedDivider = Color(0xFF6B6B6B), text = Color(0xFF000000), textSecondary = Color(0xFF1F1F1F),
    primary = Color(0xFF0B3D26), onPrimary = Color(0xFFFFFFFF), halo = Color(0xFFC8DCCD),
    success = Color(0xFF0A4D27), successBg = Color(0xFFDDF0E3),
    warning = Color(0xFF4A3200), warningBg = Color(0xFFFFF3D6), warningIconBg = Color(0xFFFCE3B0),
    danger = Color(0xFF6E1409), dangerBg = Color(0xFFFDE2DC), outline = Color(0xFF3D3D3D),
    highContrast = true,
)

/** High contrast (dark): white text on black, a light green and light status colours, at least 7:1. */
val HighContrastDark = CalmColors(
    background = Color(0xFF000000), card = Color(0xFF141414), muted = Color(0xFF1F1F1F), chip = Color(0xFF262626),
    divider = Color(0xFFA0A0A0), mutedDivider = Color(0xFFA0A0A0), text = Color(0xFFFFFFFF), textSecondary = Color(0xFFE6E6E6),
    primary = Color(0xFF9EE0BC), onPrimary = Color(0xFF000000), halo = Color(0xFF1F4A33),
    success = Color(0xFFA6F0C2), successBg = Color(0xFF0F2E1C),
    warning = Color(0xFFFFD98A), warningBg = Color(0xFF2E2410), warningIconBg = Color(0xFF3D2F12),
    danger = Color(0xFFFFB8AC), dangerBg = Color(0xFF3A1512), outline = Color(0xFFC8C8C8),
    highContrast = true,
)

/** The palette for a dark or light theme, normal or high contrast. */
fun calmColors(dark: Boolean, highContrast: Boolean): CalmColors = when {
    highContrast && dark -> HighContrastDark
    highContrast -> HighContrastLight
    dark -> DarkCalm
    else -> LightCalm
}

val LocalCalm = staticCompositionLocalOf { LightCalm }

val Atkinson = FontFamily(
    Font(R.font.atkinson_regular, FontWeight.Normal),
    Font(R.font.atkinson_bold, FontWeight.Bold),
)

private fun calmTypography(): Typography {
    val base = TextStyle(fontFamily = Atkinson)
    return Typography(
        displaySmall = base.copy(fontSize = 52.sp, fontWeight = FontWeight.Bold, lineHeight = 58.sp),
        headlineMedium = base.copy(fontSize = 32.sp, fontWeight = FontWeight.Bold, lineHeight = 38.sp),
        headlineSmall = base.copy(fontSize = 28.sp, fontWeight = FontWeight.Bold, lineHeight = 34.sp),
        titleLarge = base.copy(fontSize = 22.sp, fontWeight = FontWeight.Bold, lineHeight = 28.sp),
        titleMedium = base.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold, lineHeight = 24.sp),
        titleSmall = base.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold, lineHeight = 20.sp, letterSpacing = 1.sp),
        bodyLarge = base.copy(fontSize = 18.sp, lineHeight = 25.sp),
        bodyMedium = base.copy(fontSize = 16.sp, lineHeight = 22.sp),
        bodySmall = base.copy(fontSize = 15.sp, lineHeight = 20.sp),
        labelLarge = base.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold, lineHeight = 24.sp),
        labelMedium = base.copy(fontSize = 15.sp, lineHeight = 20.sp),
    )
}

/**
 * Picks dark when [mode] is DARK, or SYSTEM and the system is dark. [largeText] scales all text by 1.2;
 * [highContrast] uses the high-contrast palettes.
 */
@Composable
fun AppTheme(mode: ThemeMode = ThemeMode.SYSTEM, largeText: Boolean = false, highContrast: Boolean = false, content: @Composable () -> Unit) {
    val dark = mode == ThemeMode.DARK || (mode == ThemeMode.SYSTEM && isSystemInDarkTheme())
    val calm = calmColors(dark, highContrast)
    val scheme = if (dark) {
        darkColorScheme(
            primary = calm.primary, onPrimary = calm.onPrimary, background = calm.background, onBackground = calm.text,
            surface = calm.background, onSurface = calm.text, onSurfaceVariant = calm.textSecondary,
            surfaceContainer = calm.card, surfaceContainerHigh = calm.card, outline = calm.outline, outlineVariant = calm.divider,
            secondaryContainer = calm.halo, onSecondaryContainer = calm.text, error = calm.danger,
        )
    } else {
        lightColorScheme(
            primary = calm.primary, onPrimary = calm.onPrimary, background = calm.background, onBackground = calm.text,
            surface = calm.background, onSurface = calm.text, onSurfaceVariant = calm.textSecondary,
            surfaceContainer = calm.card, surfaceContainerHigh = calm.card, outline = calm.outline, outlineVariant = calm.divider,
            secondaryContainer = calm.halo, onSecondaryContainer = calm.text, error = calm.danger,
        )
    }
    val density = LocalDensity.current
    val scaled = if (largeText) Density(density.density, density.fontScale * 1.2f) else density
    CompositionLocalProvider(LocalCalm provides calm, LocalDensity provides scaled) {
        MaterialTheme(colorScheme = scheme, typography = calmTypography(), content = content)
    }
}
