package dev.imagh.pft.app.ui.goals

import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.ledger.goal.GoalLists
import io.kotest.matchers.shouldBe
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The Goals screen drawn from a state (slice G5a): what shows before the first read, when there is nothing, and when
 * every goal is archived, and that it offers no add button while there is no goal form. Rows with real goals are in
 * `GoalsFlowTest`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xxhdpi")
class GoalsScreenTest {
    @get:Rule
    val compose = HostedComposeRule()

    private var backs = 0
    private var density = 1f

    private val detail = "Set a savings target, then add transactions to it from their detail."

    private fun show(state: GoalsUiState) {
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                density = androidx.compose.ui.platform.LocalDensity.current.density
                GoalsScreen(state, back = { backs++ })
            }
        }
        compose.waitForIdle()
    }

    private fun count(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().size

    private fun clickables() = compose.onAllNodes(hasClickAction()).fetchSemanticsNodes().size

    private fun SemanticsNodeInteraction.touchHeight() = fetchSemanticsNode().touchBoundsInRoot.height

    @Test
    fun `before the first read it shows only the title and Back`() {
        show(GoalsUiState())

        compose.onNodeWithText("Goals").assertIsDisplayed()
        count("No goals yet") shouldBe 0
        count("None yet") shouldBe 0
        clickables() shouldBe 1
    }

    @Test
    fun `with no goals it says so and how to start, and offers no add button while there is no form`() {
        show(GoalsUiState(loaded = true))

        compose.onNodeWithText("None yet").assertIsDisplayed()
        compose.onNodeWithText("No goals yet").assertIsDisplayed()
        compose.onNodeWithText(detail).assertIsDisplayed()
        // Back alone: no floating button and no empty-state button that would do nothing.
        clickables() shouldBe 1
    }

    @Test
    fun `Back is at least 48dp to touch and goes back`() {
        show(GoalsUiState(loaded = true))

        val back = compose.onNodeWithContentDescription("Back")
        assertTrue("Back is ${back.touchHeight()} px tall", back.touchHeight() >= 48 * density)
        back.performClick()

        backs shouldBe 1
    }

    @Test
    fun `with every goal archived the subtitle counts no active goals and the empty state is not shown`() {
        show(GoalsUiState(loaded = true, lists = GoalLists(emptyList(), listOf(GoalFixtures.summary()))))

        compose.onNodeWithText("0 active").assertIsDisplayed()
        val header = compose.onNodeWithText("Archived (1)")
        header.assertIsDisplayed()
        assertTrue("the header is ${header.touchHeight()} px tall", header.touchHeight() >= 48 * density)
        count("No goals yet") shouldBe 0
        count("Emergency fund") shouldBe 0
    }
}
