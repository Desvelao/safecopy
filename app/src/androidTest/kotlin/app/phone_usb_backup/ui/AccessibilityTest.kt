package app.phone_usb_backup.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.phone_usb_backup.core.settings.ThemeMode
import app.phone_usb_backup.ui.theme.AppTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The accessibility rules of AGENTS.md on the shared controls: 48dp targets, selection exposed to TalkBack. */
@RunWith(AndroidJUnit4::class)
class AccessibilityTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun themePillsAreRadioButtonsAndBigEnough() {
        compose.setContent {
            var selected by remember { mutableIntStateOf(0) }
            AppTheme(ThemeMode.LIGHT) { ChoicePills(listOf("System", "Light", "Dark"), selected, { selected = it }) }
        }
        val radio = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)
        compose.onNodeWithText("System").assertIsSelected()
        compose.onNodeWithText("Dark").assertIsNotSelected().assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("Dark").assertIsSelected()
        compose.onNodeWithText("System").assertIsNotSelected()
        compose.onNodeWithText("Light").assert(radio)
    }

    @Test
    fun textSizePillsAreBigEnough() {
        compose.setContent { AppTheme(ThemeMode.LIGHT) { LabelledPills("Text size", listOf("Normal", "Large"), 0, {}) } }
        compose.onNodeWithText("Normal").assertIsSelected().assertHeightIsAtLeast(52.dp)
        compose.onNodeWithText("Large").assertIsNotSelected().assertHeightIsAtLeast(52.dp)
    }
}
