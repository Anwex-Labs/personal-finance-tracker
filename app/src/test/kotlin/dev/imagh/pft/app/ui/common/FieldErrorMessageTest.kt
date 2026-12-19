package dev.imagh.pft.app.ui.common

import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * `FieldError.message()`: the one place a field error becomes the text the user reads (plan B1b),
 * shared by every field block. Each error kind has its own string.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xxhdpi")
class FieldErrorMessageTest {
    @get:Rule
    val compose = HostedComposeRule()

    private var error by mutableStateOf<FieldError>(FieldError.Required)

    private fun show(shown: FieldError) {
        error = shown
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) { Text(error.message()) }
        }
        compose.waitForIdle()
    }

    @Test
    fun `Required reads Required`() {
        show(FieldError.Required)
        compose.onNodeWithText("Required").assertIsDisplayed()
    }

    @Test
    fun `TooLong names its limit`() {
        show(FieldError.TooLong(100))
        compose.onNodeWithText("At most 100 characters").assertIsDisplayed()
    }

    @Test
    fun `InvalidLastFour asks for exactly four digits`() {
        show(FieldError.InvalidLastFour)
        compose.onNodeWithText("Enter exactly 4 digits").assertIsDisplayed()
    }

    @Test
    fun `InvalidAmount asks for a valid amount`() {
        show(FieldError.InvalidAmount)
        compose.onNodeWithText("Enter a valid amount").assertIsDisplayed()
    }

    @Test
    fun `Duplicate says the name is already in use`() {
        show(FieldError.Duplicate)
        compose.onNodeWithText("Already in use").assertIsDisplayed()
    }

    @Test
    fun `SameAccount asks for a different account`() {
        show(FieldError.SameAccount)
        compose.onNodeWithText("Choose a different account").assertIsDisplayed()
    }

    @Test
    fun `InvalidPercent asks for a whole number from 1 to 100`() {
        show(FieldError.InvalidPercent)
        compose.onNodeWithText("Enter a whole number from 1 to 100").assertIsDisplayed()
    }

    @Test
    fun `EndsBeforeStart asks for a date on or after the start`() {
        show(FieldError.EndsBeforeStart)
        compose.onNodeWithText("Must be on or after the start date").assertIsDisplayed()
    }

    @Test
    fun `TooMany names how many may be chosen`() {
        show(FieldError.TooMany(50))
        compose.onNodeWithText("Choose at most 50").assertIsDisplayed()
    }

    @Test
    fun `OutOfRange names its bounds`() {
        show(FieldError.OutOfRange(1, 99))
        compose.onNodeWithText("Enter a whole number from 1 to 99").assertIsDisplayed()
    }

    @Test
    fun `Unavailable asks for another choice`() {
        show(FieldError.Unavailable)
        compose.onNodeWithText("No longer available. Choose another").assertIsDisplayed()
    }

    @Test
    fun `StartTooOld names how far back a first date may be`() {
        show(FieldError.StartTooOld(366))
        compose.onNodeWithText("The first date can be at most 366 days ago").assertIsDisplayed()
    }

    @Test
    fun `InvalidRate asks for a rate from 0 to 100 with at most two decimals`() {
        show(FieldError.InvalidRate)
        compose.onNodeWithText("Enter a rate from 0 to 100 with at most two decimals").assertIsDisplayed()
    }

    @Test
    fun `SetEmisPaid asks how many EMIs were already paid`() {
        show(FieldError.SetEmisPaid)
        compose.onNodeWithText("Set how many EMIs were already paid").assertIsDisplayed()
    }
}
