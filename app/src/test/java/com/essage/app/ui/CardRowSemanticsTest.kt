package com.essage.app.ui

import android.app.Application
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.essage.core.designsystem.component.EssageSwitch
import com.essage.core.designsystem.theme.EssageTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What a screen reader gets from a card row: one control with the right role. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class CardRowSemanticsTest {
    @get:Rule
    val compose = createComposeRule()

    private fun hasRole(role: Role) = SemanticsMatcher.expectValue(SemanticsProperties.Role, role)

    @Test
    fun aClickableRowIsOneButton() {
        var clicks = 0
        compose.setContent {
            EssageTheme { CardRow(title = "Blocked numbers", subtitle = "Who can't text you", onClick = { clicks++ }) }
        }
        compose.onNodeWithText("Blocked numbers", useUnmergedTree = false).assert(hasClickAction()).assert(hasRole(Role.Button)).performClick()
        assertEquals(1, clicks)
    }

    @Test
    fun aSwitchRowTogglesFromAnywhereAndIsOneSwitch() {
        var on = false
        compose.setContent {
            EssageTheme {
                CardRow(
                    title = "Auto-copy",
                    trailing = { EssageSwitch(checked = on, onCheckedChange = { on = it }) },
                    checked = on,
                    onCheckedChange = { on = it },
                )
            }
        }
        val row = compose.onNodeWithText("Auto-copy")
        row.assert(hasRole(Role.Switch)).assertIsOff().performClick()
        compose.waitForIdle()
        assertEquals(true, on)
    }

    @Test
    fun aDisabledSwitchRowDoesNotToggle() {
        var on = false
        compose.setContent {
            EssageTheme {
                CardRow(title = "Lock", checked = on, onCheckedChange = { on = it }, enabled = false)
            }
        }
        compose.onNodeWithText("Lock").performClick()
        assertEquals(false, on)
    }

    @Test
    fun aSwitchRowThatIsOnReportsOn() {
        compose.setContent {
            EssageTheme { CardRow(title = "Lock", checked = true, onCheckedChange = {}) }
        }
        compose.onNodeWithText("Lock").assertIsOn()
    }
}
