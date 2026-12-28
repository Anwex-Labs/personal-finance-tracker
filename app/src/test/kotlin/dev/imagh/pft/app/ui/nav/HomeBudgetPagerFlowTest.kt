package dev.imagh.pft.app.ui.nav

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.navigation.compose.rememberNavController
import dev.imagh.pft.app.data.PftDatabase
import dev.imagh.pft.app.data.QueryWorld
import dev.imagh.pft.app.data.QueryWorld.Companion.ist
import dev.imagh.pft.app.data.QueryWorld.Companion.rs
import dev.imagh.pft.app.data.common.EpochMillis
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.app.testing.closeWhenIdle
import dev.imagh.pft.app.testing.testAppLock
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.home.HomeCardTags
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.budget.BudgetCounting
import dev.imagh.pft.budget.BudgetDraft
import dev.imagh.pft.budget.BudgetSettingKeys
import dev.imagh.pft.budget.period.BudgetSchedule
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.transaction.LineDraft
import dev.imagh.pft.ledger.transaction.TransactionDraft
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.money.Paise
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
 * Home's budget pager end to end (slice D D4f, plan BD17, §12 Q12): real in-memory Room through [PftNavHost] with a
 * fixed clock ("now" is 2026-11-15 10:00 in `Asia/Kolkata`, so a monthly budget from 1 Nov has 16 days left). Budgets
 * are pinned the way the owner does it, from their details. Every test that comes back to Home waits for what its own
 * write changed on Home (the pager's pages), so no read is still in flight when the database closes.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h1400dp-xxhdpi")
class HomeBudgetPagerFlowTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val database: PftDatabase = TestDatabase.create()
    private val kit = RoomTestKit(database)
    private val world = QueryWorld(kit)
    private val now = Clock.fixed(ist(2026, 11, 15, 10), RoomTestKit.ZONE)

    @After
    fun closeDatabase() = database.closeWhenIdle()

    /** The household, two budgets (a monthly one and one with no end) and ₹5,100.00 spent this month. */
    private fun seed() =
        runBlocking {
            world.start()
            kit.budgets.create(BudgetDraft("Groceries", monthly(), Paise(rs(8_000)), counting()))
            kit.budgets.create(BudgetDraft("Goa trip", open(), Paise(rs(50_000)), counting()))
            kit.transactions.create(
                TransactionDraft(
                    TransactionType.EXPENSE,
                    Paise(rs(5_100)),
                    ist(2026, 11, 10, 9),
                    world.bank.meta.id,
                    title = "Big Basket",
                    lines = listOf(LineDraft(amount = Paise(rs(5_100)), categoryId = world.groceries.meta.id)),
                ),
            )
        }

    private fun counting() = BudgetCounting.Auto()

    private fun monthly() = BudgetSchedule(PeriodType.MONTHLY, LocalDate.of(2026, 11, 1))

    private fun open() = BudgetSchedule(PeriodType.NONE, LocalDate.of(2026, 11, 3))

    private fun showHost() {
        compose.setContent {
            val navController = rememberNavController()
            PftTheme(ThemePrefs(dynamicColor = false)) {
                PftNavHost(
                    AppServices(database, EpochMillis.clock()),
                    hasIdentity = true,
                    lock = testAppLock(),
                    navController = navController,
                    clock = { now },
                )
            }
        }
        compose.awaitHomeLoaded()
    }

    private fun awaitText(text: String) =
        awaitMain {
            compose.waitForIdle()
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }

    /** Waits until a page says it is [text] ("Card 1 of 3"): pages that only a read after the write shows. */
    private fun awaitPosition(text: String) =
        awaitMain {
            compose.waitForIdle()
            text in position()
        }

    private fun pins(): List<BudgetId> =
        runBlocking { BudgetSettingKeys.parseHomeIds(kit.settings.get(BudgetSettingKeys.HOME_BUDGET_IDS)) }

    /** From any tab: the Budgets tab, the detail of [name], then its overflow item [item], and back to the list. */
    private fun fromDetail(
        name: String,
        item: String,
        pinned: Int,
    ) {
        compose.tab("Budgets").performClick()
        awaitText(name)
        compose.onNodeWithText(name).performClick()
        awaitText("Monthly, from the 1st".takeIf { name == "Groceries" } ?: "No end, since Nov 3, 2026")
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText(item).performClick()
        awaitMain {
            compose.waitForIdle()
            pins().size == pinned
        }
        compose.onNodeWithContentDescription("Back").performClick()
        awaitText("Budgets")
    }

    private fun pinBoth() {
        fromDetail("Groceries", "Show on Home", pinned = 1)
        fromDetail("Goa trip", "Show on Home", pinned = 2)
        compose.tab("Home").performClick()
        awaitPosition("Card 1 of 3")
    }

    private fun swipeToNextCard() {
        compose.onNodeWithTag(HomeCardTags.PAGER).performTouchInput { swipeLeft() }
        compose.waitForIdle()
    }

    private fun position() =
        compose
            .onAllNodes(
                SemanticsMatcher.keyIsDefined(SemanticsProperties.StateDescription),
            ).fetchSemanticsNodes()
            .mapNotNull { it.config.getOrNull(SemanticsProperties.StateDescription) }

    @Test
    fun `with no pins Home shows the month card only, with no pager, no dots and nothing to swipe`() {
        seed()
        showHost()

        compose.onNodeWithText("Household · November").assertIsDisplayed()
        compose.onAllNodesWithTag(HomeCardTags.PAGER).fetchSemanticsNodes().size shouldBe 0
        compose.onAllNodesWithTag(HomeCardTags.INDICATOR).fetchSemanticsNodes().size shouldBe 0
        compose.onNodeWithText("Household · November").performTouchInput { swipeLeft() }
        compose.waitForIdle()

        compose.onNodeWithText("Household · November").assertIsDisplayed()
        position() shouldBe emptyList()
    }

    @Test
    fun `after pinning Groceries then Goa trip, Home starts on This month and a swipe shows each in pin order`() {
        seed()
        showHost()

        pinBoth()

        compose.onNodeWithText("Household · November").assertIsDisplayed()
        position().filter { it.startsWith("Card") } shouldBe listOf("Card 1 of 3")
        swipeToNextCard()
        val groceries = "Groceries, November: ₹5,100.00 of ₹8,000.00, 63%, ₹2,900.00 left, 16 days left"
        compose.onNode(hasContentDescription(groceries)).assertIsDisplayed()
        swipeToNextCard()
        compose.onNode(hasContentDescription("Goa trip, no end, since Nov 3", substring = true)).assertIsDisplayed()
        position().filter { it.startsWith("Card") } shouldBe listOf("Card 3 of 3")
    }

    @Test
    fun `tapping a budget page opens that budget's detail, and Back returns to Home on the same page`() {
        seed()
        showHost()
        pinBoth()
        swipeToNextCard()

        compose.onNode(hasContentDescription("Groceries, November", substring = true)).performClick()
        awaitText("Monthly, from the 1st")

        compose.onNodeWithText("Monthly, from the 1st").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
        awaitPosition("Card 2 of 3")
        compose.onNode(hasContentDescription("Groceries, November", substring = true)).assertIsDisplayed()
    }

    @Test
    fun `unpinning Groceries from its detail leaves This month and Goa trip`() {
        seed()
        showHost()
        pinBoth()

        fromDetail("Groceries", "Remove from Home", pinned = 1)
        compose.tab("Home").performClick()
        awaitPosition("Card 1 of 2")

        compose.onNodeWithText("Household · November").assertIsDisplayed()
        swipeToNextCard()
        compose.onNode(hasContentDescription("Goa trip", substring = true)).assertIsDisplayed()
        compose.onAllNodes(hasText("Groceries", substring = true)).fetchSemanticsNodes().size shouldBe 0
    }
}
