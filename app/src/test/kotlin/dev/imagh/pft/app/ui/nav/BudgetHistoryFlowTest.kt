package dev.imagh.pft.app.ui.nav

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.navigation.compose.rememberNavController
import dev.imagh.pft.app.data.PftDatabase
import dev.imagh.pft.app.data.QueryWorld.Companion.ist
import dev.imagh.pft.app.data.common.EpochMillis
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.app.testing.closeWhenIdle
import dev.imagh.pft.app.testing.testAppLock
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.budget.BudgetCounting
import dev.imagh.pft.budget.BudgetDraft
import dev.imagh.pft.budget.period.BudgetSchedule
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.money.Paise
import io.kotest.matchers.comparables.shouldBeLessThan
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Clock
import java.time.LocalDate

/**
 * The History section of the budget detail end to end (slice D D4e, plan BD11): real in-memory Room, the real
 * navigation host and the real services; a budget is created through the services and edited through the form, and
 * what the detail shows is read from the audit trail. "Today" is 22 Nov 2026 in Kolkata.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h1400dp-xxhdpi")
class BudgetHistoryFlowTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val database: PftDatabase = TestDatabase.create()
    private val kit = RoomTestKit(database)
    private val now = Clock.fixed(ist(2026, 11, 22, 10), RoomTestKit.ZONE)

    @After
    fun closeDatabase() = database.closeWhenIdle()

    private fun <T> blocking(block: suspend () -> T): T = runBlocking { block() }

    private fun show() {
        compose.setContent {
            val navController = rememberNavController()
            PftTheme(ThemePrefs(dynamicColor = false)) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1f)) {
                    PftNavHost(
                        AppServices(database, EpochMillis.clock()),
                        hasIdentity = true,
                        lock = testAppLock(),
                        navController = navController,
                        clock = { now },
                    )
                }
            }
        }
        awaitMain {
            compose.waitForIdle()
            compose.tabCount() == TAB_ORDER.size
        }
    }

    private fun awaitText(text: String) =
        awaitMain {
            compose.waitForIdle()
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }

    private fun awaitEntry(title: String) =
        awaitMain {
            compose.waitForIdle()
            compose.onAllNodes(hasContentDescription("$title, ", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }

    private fun entries(title: String) = compose.onAllNodes(hasContentDescription("$title, ", substring = true))

    @Test
    fun `after an edit the detail's History lists the edit above the creation, newest first`() {
        blocking {
            kit.initialise()
            val monthly = BudgetSchedule(PeriodType.MONTHLY, LocalDate.of(2026, 11, 1))
            kit.budgets.create(BudgetDraft("Groceries", monthly, Paise(8_000_00), BudgetCounting.Auto()))
        }
        show()
        compose.tab("Budgets").performClick()
        awaitText("of ₹8,000.00 · ₹8,000.00 left · 9 days left")
        compose.onNodeWithContentDescription("Actions for Groceries").performClick()
        compose.onNodeWithText("Edit").performClick()
        awaitText("Edit budget")
        awaitText("Alert at")
        compose.onNodeWithText("8,000.00").performTextReplacement("9,000")
        compose.onNodeWithText("Save").performClick()
        awaitText("of ₹9,000.00 · ₹9,000.00 left · 9 days left")

        compose.onNodeWithText("Groceries").performClick()
        awaitText("History")
        awaitEntry("Edited")

        // The date reads in the phone's order (en-US under Robolectric): "Nov 1".
        val edited = compose.onNode(hasContentDescription("Edited, ", substring = true))
        val created = compose.onNode(hasContentDescription("Created, ", substring = true))
        edited.assert(hasContentDescription("Limit ₹8,000.00 → ₹9,000.00 from Nov 1", substring = true))
        created.assert(hasContentDescription("Name Groceries", substring = true))
        created.assert(hasContentDescription("Limit ₹8,000.00", substring = true))
        // One entry per row that shows: the first revision's creation is part of "Created", so there are two in all.
        entries("Edited").fetchSemanticsNodes().size shouldBe 1
        entries("Created").fetchSemanticsNodes().size shouldBe 1
        edited.fetchSemanticsNode().boundsInRoot.top shouldBeLessThan created.fetchSemanticsNode().boundsInRoot.top
    }
}
