package dev.imagh.pft.app.ui.transactions

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.common.drawSheetWindow
import dev.imagh.pft.app.ui.goals.GoalPickerSheet
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.ledger.ids.GoalId
import dev.imagh.pft.money.Paise
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Golden screenshots of the goal part of the transaction detail (slice G6b, mockup panels 13 to 18), in new goldens
 * only: the "Goal" fact, the overflow menu of a goal-linked expense, a deleted goal's fact, and the goal picker with
 * goals (light, and at 200% text) and without (dark). Sheets and menus are drawn with `drawSheetWindow`. Hand-built
 * state, no database. Fake data only.
 *
 * Record with `./gradlew :app:recordRoborazziDebug --tests '*TransactionDetailGoalScreenshotTest'`; verify runs as
 * part of `check`. `TransactionDetailGoalScreenTest` and `GoalPickerSheetTest` carry correctness.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h1100dp-notnight-xxhdpi")
class TransactionDetailGoalScreenshotTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val none = DetailActions({}, {}, {}, {}, {})

    private val choices =
        listOf(
            choice("g-down", "Down payment", saved = 1_000_000, target = 50_000_000),
            choice("g-fund", "Emergency fund", saved = 5_500_000, target = 10_000_000),
            choice("g-goa", "Goa trip", saved = 1_800_000, target = 6_000_000),
            choice("g-laptop", "New laptop", saved = 8_500_000, target = 8_000_000, reached = true),
        )

    private fun choice(
        id: String,
        name: String,
        saved: Long,
        target: Long,
        reached: Boolean = false,
    ) = GoalChoice(id, name, Paise(saved), Paise(target), reached)

    private fun linkedTo(fact: GoalFact) =
        TransactionDetailUiState(
            loaded = true,
            detail =
                TransactionDetail(
                    EntryFixtures.txn(title = "Index fund SIP", amount = 400_000).copy(goalId = GoalId(fact.goalId)),
                    listOf(EntryFixtures.line()),
                    null,
                ),
            names = EntryFixtures.names,
            goalFact = fact,
        )

    private val linked = linkedTo(GoalFact("g-fund", "Emergency fund"))

    private fun show(state: TransactionDetailUiState): () -> Int {
        var canvas = 0
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                canvas = PftTheme.surfaces.canvas.toArgb()
                Surface(Modifier.fillMaxSize().testTag("screen"), color = PftTheme.surfaces.canvas) {
                    TransactionDetailScreen(state, none)
                }
            }
        }
        compose.waitForIdle()
        return { canvas }
    }

    private fun captureScreen(
        name: String,
        state: TransactionDetailUiState,
    ) {
        show(state)
        compose.onNodeWithTag("screen").captureRoboImage("src/test/screenshots/$name.png")
    }

    private fun capturePicker(
        name: String,
        offered: List<GoalChoice>,
    ) {
        var canvas = 0
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                canvas = PftTheme.surfaces.canvas.toArgb()
                GoalPickerSheet(offered, onPick = {}, onNewGoal = {}, onDismiss = {})
            }
        }
        compose.waitForIdle()
        compose
            .drawSheetWindow(containing = "Add to goal", background = canvas)
            .captureRoboImage("src/test/screenshots/$name.png")
    }

    @Test
    fun factLight() = captureScreen("transaction-detail-goal-fact-light", linked)

    @Test
    fun deletedLight() = captureScreen("transaction-detail-goal-deleted-light", linkedTo(GoalFact("g-gone", null)))

    @Test
    fun menuLinkedLight() {
        val canvas = show(linked)
        compose.onNodeWithContentDescription("More options").performClick()
        compose.waitForIdle()
        compose
            .drawSheetWindow(containing = "Remove from goal", background = canvas())
            .captureRoboImage("src/test/screenshots/transaction-detail-goal-menu-linked-light.png")
    }

    @Test
    @Config(qualifiers = "w393dp-h851dp-notnight-xxhdpi")
    fun pickerLight() = capturePicker("goal-picker-light", choices)

    @Test
    @Config(qualifiers = "w393dp-h851dp-night-xxhdpi")
    fun pickerEmptyDark() = capturePicker("goal-picker-empty-dark", emptyList())

    @Test
    @Config(qualifiers = "w393dp-h851dp-notnight-xxhdpi")
    fun pickerLargeTextLight() {
        // The sheet is its own window and takes its density from the system, not from the caller's LocalDensity.
        RuntimeEnvironment.setFontScale(2f)
        capturePicker("goal-picker-large-text-light", choices)
    }
}
