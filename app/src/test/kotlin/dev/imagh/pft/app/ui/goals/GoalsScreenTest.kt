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
 * every goal is archived, its add button and what a row opens. Rows with real goals are in `GoalsFlowTest`, and the
 * form it opens in `GoalEditFlowTest`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xxhdpi")
class GoalsScreenTest {
    @get:Rule
    val compose = HostedComposeRule()

    private var backs = 0
    private var adds = 0
    private val opened = mutableListOf<String>()
    private var density = 1f

    private val detail = "Set a savings target, then add transactions to it from their detail."

    private fun show(state: GoalsUiState) {
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                density = androidx.compose.ui.platform.LocalDensity.current.density
                GoalsScreen(state, back = { backs++ }, add = { adds++ }, open = { opened += it.value })
            }
        }
        compose.waitForIdle()
    }

    private fun count(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().size

    private fun clickables() = compose.onAllNodes(hasClickAction()).fetchSemanticsNodes().size

    private fun SemanticsNodeInteraction.touchHeight() = fetchSemanticsNode().touchBoundsInRoot.height

    @Test
    fun `before the first read it shows the title, Back and the add button, never the empty state`() {
        show(GoalsUiState())

        compose.onNodeWithText("Goals").assertIsDisplayed()
        count("No goals yet") shouldBe 0
        count("None yet") shouldBe 0
        count("Add goal") shouldBe 0
        clickables() shouldBe 2
    }

    @Test
    fun `with no goals it says so and how to start, and both add controls add, each at least 48dp`() {
        show(GoalsUiState(loaded = true))

        compose.onNodeWithText("None yet").assertIsDisplayed()
        compose.onNodeWithText("No goals yet").assertIsDisplayed()
        compose.onNodeWithText(detail).assertIsDisplayed()
        // Back, the floating button and the empty state's button.
        clickables() shouldBe 3
        val floating = compose.onNodeWithContentDescription("Add goal")
        val button = compose.onNodeWithText("Add goal")
        for (add in listOf(floating, button)) {
            assertTrue("Add goal is ${add.touchHeight()} px tall", add.touchHeight() >= 48 * density)
            add.performClick()
        }
        adds shouldBe 2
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

    @Test
    fun `each row, active or archived, opens its own goal and is at least 48dp to touch`() {
        show(
            GoalsUiState(
                loaded = true,
                lists = GoalLists(listOf(GoalFixtures.summary("Goa trip")), listOf(GoalFixtures.summary("Old fund"))),
            ),
        )
        compose.onNodeWithText("Archived (1)").performClick()
        compose.waitForIdle()

        for (name in listOf("Old fund", "Goa trip")) {
            val row = compose.onNodeWithText(name)
            assertTrue("$name is ${row.touchHeight()} px tall", row.touchHeight() >= 48 * density)
            row.performClick()
        }

        opened shouldBe listOf("g-Old fund", "g-Goa trip")
    }
}
