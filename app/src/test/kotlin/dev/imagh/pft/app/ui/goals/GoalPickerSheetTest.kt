package dev.imagh.pft.app.ui.goals

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.espresso.Espresso
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.app.ui.transactions.GoalChoice
import dev.imagh.pft.money.Paise
import io.kotest.matchers.shouldBe
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * [GoalPickerSheet] drawn from plain state (slice G6b, plan GD12): the active goals in the order given, each with
 * what it has saved of its target, the empty words with New goal, one answer per opening, and what Back does. The flow
 * test covers it over real goals and navigation.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xxhdpi")
class GoalPickerSheetTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val choices =
        listOf(
            GoalChoice("g-car", "Car", Paise(1_000_000), Paise(50_000_000), reached = false),
            GoalChoice("g-laptop", "Laptop", Paise(8_500_000), Paise(8_000_000), reached = true),
        )
    private val picked = mutableListOf<String>()
    private var newGoals = 0
    private var dismissals = 0
    private var density = 1f
    private var open by mutableStateOf(true)

    private val textStartAfterTileDp = 72f

    private fun show(offered: List<GoalChoice> = choices) {
        compose.setContent {
            density = LocalDensity.current.density
            PftTheme(ThemePrefs(dynamicColor = false)) {
                if (open) {
                    GoalPickerSheet(offered, { picked += it }, { newGoals++ }, {
                        dismissals++
                        open = false
                    })
                }
            }
        }
        compose.waitForIdle()
    }

    private fun exists(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    private fun top(text: String) =
        compose
            .onNodeWithText(text)
            .fetchSemanticsNode()
            .positionInRoot.y

    private fun assertButton(text: String) {
        val row = compose.onNodeWithText(text)
        row.assertHasClickAction()
        val touch = row.fetchSemanticsNode().touchBoundsInRoot
        (touch.height / density >= 48f) shouldBe true
        row.fetchSemanticsNode().config.getOrNull(SemanticsProperties.Role) shouldBe Role.Button
    }

    @Test
    fun `it lists the goals in the order given, each with what it has saved of its target and Reached in words`() {
        show()

        compose.onNodeWithText("Add to goal").assertIsDisplayed()
        compose.onNodeWithText("₹10,000.00 of ₹5,00,000.00").assertIsDisplayed()
        compose.onNodeWithText("₹85,000.00 of ₹80,000.00 · Reached").assertIsDisplayed()
        (top("Car") < top("Laptop")) shouldBe true
        exists("New goal") shouldBe false
    }

    @Test
    fun `each goal row is a button with a touch target of at least 48dp`() {
        show()

        listOf("Car", "Laptop").forEach(::assertButton)
    }

    @Test
    fun `each goal row has a tile before its name that TalkBack does not speak`() {
        show()

        listOf(
            "Car" to "₹10,000.00 of ₹5,00,000.00",
            "Laptop" to "₹85,000.00 of ₹80,000.00 · Reached",
        ).forEach { (name, amounts) ->
            val row = compose.onNodeWithText(name).fetchSemanticsNode()
            val title = compose.onNodeWithText(name, useUnmergedTree = true).fetchSemanticsNode()
            // 16dp of padding, the 40dp tile and 16dp of gap come before the words.
            ((title.positionInRoot.x - row.positionInRoot.x) / density >= textStartAfterTileDp) shouldBe true
            row.config[SemanticsProperties.Text].map { it.text } shouldBe listOf(name, amounts)
            row.config.getOrNull(SemanticsProperties.ContentDescription) shouldBe null
        }
    }

    @Test
    fun `tapping a goal hands its id to onPick once and closes the sheet`() {
        show()

        compose.onNodeWithText("Laptop").performClick()
        compose.waitForIdle()

        picked shouldBe listOf("g-laptop")
        dismissals shouldBe 1
        newGoals shouldBe 0
    }

    @Test
    fun `a second tap while the sheet slides out picks nothing more`() {
        show()

        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Car").performClick()
        compose.onNodeWithText("Laptop").performClick()
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        picked shouldBe listOf("g-car")
        dismissals shouldBe 1
    }

    @Test
    fun `with no goals it says so and New goal, a button of at least 48dp, asks for the form once`() {
        show(offered = emptyList())

        compose.onNodeWithText("No goals yet").assertIsDisplayed()
        assertButton("New goal")

        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("New goal").performClick()
        compose.onNodeWithText("New goal").performClick()
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        newGoals shouldBe 1
        picked shouldBe emptyList()
    }

    @Test
    fun `Back closes the sheet without picking anything`() {
        show()

        Espresso.pressBack()
        compose.waitForIdle()

        exists("Car") shouldBe false
        picked shouldBe emptyList()
        newGoals shouldBe 0
        dismissals shouldBe 1
    }
}
