package app.phone_usb_backup.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

/** WCAG contrast of the palettes: text and status colours must stay readable, more so in high contrast. */
class ContrastTest {
    private fun channel(v: Float): Double = if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
    private fun luminance(c: Color) = 0.2126 * channel(c.red) + 0.7152 * channel(c.green) + 0.0722 * channel(c.blue)

    private fun contrast(a: Color, b: Color): Double {
        val (hi, lo) = listOf(luminance(a), luminance(b)).sortedDescending()
        return (hi + 0.05) / (lo + 0.05)
    }

    /** The pairs of text (or a status colour) and the background it is drawn on. */
    private fun pairs(c: CalmColors) = mapOf(
        "text/background" to (c.text to c.background),
        "text/card" to (c.text to c.card),
        "text/muted" to (c.text to c.muted),
        "textSecondary/background" to (c.textSecondary to c.background),
        "textSecondary/card" to (c.textSecondary to c.card),
        "onPrimary/primary" to (c.onPrimary to c.primary),
        "primary/card" to (c.primary to c.card),
        "text/halo" to (c.text to c.halo),
        "success/card" to (c.success to c.card),
        "text/warningBg" to (c.text to c.warningBg),
        "warning/warningBg" to (c.warning to c.warningBg),
        "text/dangerBg" to (c.text to c.dangerBg),
        "danger/dangerBg" to (c.danger to c.dangerBg),
    )

    private fun assertAll(name: String, c: CalmColors, min: Double) {
        pairs(c).forEach { (pair, colors) ->
            val ratio = contrast(colors.first, colors.second)
            assertTrue("$name $pair is ${"%.2f".format(ratio)}:1, needs $min:1", ratio >= min)
        }
    }

    @Test
    fun highContrastPalettesReachSevenToOne() {
        assertAll("HighContrastLight", HighContrastLight, 7.0)
        assertAll("HighContrastDark", HighContrastDark, 7.0)
    }

    @Test
    fun normalPalettesStayReadable() {
        assertAll("LightCalm", LightCalm, 4.5)
        assertAll("DarkCalm", DarkCalm, 4.5)
    }

    @Test
    fun highContrastBordersAreVisible() {
        // Dividers and outlines are UI parts: WCAG asks 3:1 against what they sit on.
        for (c in listOf(HighContrastLight, HighContrastDark)) {
            assertTrue(contrast(c.divider, c.card) >= 3.0)
            assertTrue(contrast(c.outline, c.background) >= 3.0)
        }
    }
}
