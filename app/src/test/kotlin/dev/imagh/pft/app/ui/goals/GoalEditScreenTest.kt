package dev.imagh.pft.app.ui.goals

import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import io.kotest.matchers.shouldBe
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/**
 * The goal form drawn from a state (slice G5b): what shows before it has loaded and once the goal is gone, when Save
 * is off, the failed-save line, and the month the date dialog opens on. Typing, saving and the fields' errors against
 * real goals are in `GoalEditFlowTest`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h1100dp-xxhdpi")
class GoalEditScreenTest {
    @get:Rule
    val compose = HostedComposeRule()

    private var saves = 0
    private val failed = "Couldn't save. Try again."

    private fun show(state: GoalEditUiState) {
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                val actions = GoalEditActions(onChange = {}, save = { saves++ })
                GoalEditScreen(state, actions, today = LocalDate.of(2031, 5, 10), onBack = {})
            }
        }
        compose.waitForIdle()
    }

    private fun fields() = compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size

    private fun save() = compose.onNodeWithText("Save")

    @Test
    fun `before an edited goal has been read no field is drawn and Save is off`() {
        show(GoalEditUiState(editing = true))

        compose.onNodeWithText("Edit goal").assertIsDisplayed()
        fields() shouldBe 0
        save().assertIsNotEnabled()
    }

    @Test
    fun `a goal that was not found draws no field and cannot be saved`() {
        show(GoalEditUiState(editing = true, loaded = true, notFound = true))

        fields() shouldBe 0
        save().assertIsNotEnabled()
    }

    @Test
    fun `while a save is running Save is off`() {
        show(GoalEditUiState(loaded = true, saving = true))

        fields() shouldBe 3
        save().assertIsNotEnabled()
    }

    @Test
    fun `a loaded form saves when Save is tapped, and says nothing about a failure`() {
        show(GoalEditUiState(loaded = true))

        save().assertIsEnabled()
        save().performClick()

        saves shouldBe 1
        compose.onAllNodes(hasText(failed)).fetchSemanticsNodes().size shouldBe 0
    }

    @Test
    fun `after a failed save it says so politely`() {
        show(GoalEditUiState(loaded = true, saveFailed = true))

        val line = compose.onNodeWithText(failed).fetchSemanticsNode()
        line.config.getOrNull(SemanticsProperties.LiveRegion) shouldBe LiveRegionMode.Polite
    }

    @Test
    fun `with no target date the dialog opens on the month of the day it was given`() {
        show(GoalEditUiState(loaded = true))

        compose.onNodeWithContentDescription("Target date (optional), Not set").performClick()
        compose.waitForIdle()

        compose.onNodeWithText("May 2031").assertIsDisplayed()
    }
}
