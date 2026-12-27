package dev.imagh.pft.app.ui.transactions

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.money.Paise
import io.kotest.matchers.shouldBe
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The goal picker of [TransactionDetailScreen] drawn from a state alone (slice G6b, plan GD12): it goes away when the
 * transaction stops offering Add to goal, and at once when the form for a new goal is asked for. The flow test covers
 * the rest over real goals and navigation.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h2000dp-xxhdpi")
class TransactionDetailGoalScreenTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val choices = listOf(GoalChoice("g-car", "Car", Paise.ZERO, Paise(100_000), reached = false))

    /** A plain expense, which offers Add to goal, or one [converted] into a loan, which does not. */
    private fun stateOf(converted: Boolean) =
        TransactionDetailUiState(
            loaded = true,
            detail =
                TransactionDetail(
                    EntryFixtures.txn(neutralisedByLoanId = LoanId("l-phone").takeIf { converted }),
                    listOf(EntryFixtures.line()),
                    null,
                ),
            names = EntryFixtures.names,
            goalChoices = choices,
        )

    private var state by mutableStateOf(stateOf(converted = false))

    private fun exists(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `a picker left open goes away once the transaction no longer offers Add to goal`() {
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                TransactionDetailScreen(state, DetailActions({}, {}, {}, {}, {}))
            }
        }
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Add to goal").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Car").assertIsDisplayed()

        compose.runOnIdle { state = stateOf(converted = true) }
        compose.waitForIdle()

        exists("Car") shouldBe false
    }

    @Test
    fun `a pick whose write lands before the sheet slid out does not bring the picker back later`() {
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                TransactionDetailScreen(state, DetailActions({}, {}, {}, {}, {}))
            }
        }
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Add to goal").performClick()
        compose.waitForIdle()

        // The state changes on the frame after the tap, long before the sheet could have slid out.
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Car").performClick()
        compose.runOnUiThread { state = stateOf(converted = true) }
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
        exists("Car") shouldBe false
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.runOnIdle { state = stateOf(converted = false) }
        compose.waitForIdle()

        exists("Car") shouldBe false
    }

    @Test
    fun `a picker left open survives the detail being loaded again`() {
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                TransactionDetailScreen(state, DetailActions({}, {}, {}, {}, {}))
            }
        }
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Add to goal").performClick()
        compose.waitForIdle()

        // Not loaded yet, as when the screen is restored before its ViewModel has read the transaction.
        compose.runOnIdle { state = TransactionDetailUiState() }
        compose.waitForIdle()
        compose.runOnIdle { state = stateOf(converted = false) }
        compose.waitForIdle()

        compose.onNodeWithText("Car").assertIsDisplayed()
    }

    @Test
    fun `New goal takes the picker away at once, so it is not restored on the way back from the form`() {
        var newGoals = 0
        val actions =
            DetailActions(
                {},
                {},
                {},
                {},
                {},
                goals = DetailGoalActions(onOpenGoal = {}, onLink = {}, onUnlink = {}, onNewGoal = { newGoals++ }),
            )
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                TransactionDetailScreen(state.copy(goalChoices = emptyList()), actions)
            }
        }
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Add to goal").performClick()
        compose.waitForIdle()

        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("New goal").performClick()
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()

        newGoals shouldBe 1
        exists("No goals yet") shouldBe false
    }
}
