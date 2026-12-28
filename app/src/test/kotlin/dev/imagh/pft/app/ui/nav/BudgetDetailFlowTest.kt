package dev.imagh.pft.app.ui.nav

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.Density
import androidx.navigation.NavHostController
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
import dev.imagh.pft.app.ui.common.HeaderTags
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.budget.Budget
import dev.imagh.pft.budget.BudgetCounting
import dev.imagh.pft.budget.BudgetDraft
import dev.imagh.pft.budget.BudgetEdit
import dev.imagh.pft.budget.BudgetScope
import dev.imagh.pft.budget.BudgetSettingKeys
import dev.imagh.pft.budget.period.BudgetSchedule
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.account.AccountDraft
import dev.imagh.pft.ledger.account.AccountType
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.category.Category
import dev.imagh.pft.ledger.category.CategoryColour
import dev.imagh.pft.ledger.category.CategoryDraft
import dev.imagh.pft.ledger.category.CategoryIcon
import dev.imagh.pft.ledger.category.CategoryKind
import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.ids.TransactionId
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
import java.time.Instant
import java.time.LocalDate

/**
 * The budget detail end to end (slice D D4d, plan BD11, BD17): real in-memory Room, the real navigation host and the
 * real services, with budgets and expenses seeded through the services. It asserts what is on screen and what is
 * persisted (the setting, the audit trail), never that anything was called. "Today" is 22 Nov 2026 in Kolkata, so a
 * monthly budget from 1 Nov has nine days left. Dates read in the test locale (en-US).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h1400dp-xxhdpi")
class BudgetDetailFlowTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val database: PftDatabase = TestDatabase.create()
    private val kit = RoomTestKit(database)
    private val now = Clock.fixed(ist(2026, 11, 22, 10), RoomTestKit.ZONE)
    private var account: AccountId? = null

    @After
    fun closeDatabase() = database.closeWhenIdle()

    private fun <T> blocking(block: suspend () -> T): T = runBlocking { block() }

    private fun start() {
        blocking {
            kit.initialise()
            account =
                kit.accounts
                    .create(AccountDraft("Cash", AccountType.CASH, Paise(0)))
                    .meta.id
        }
    }

    private fun monthly(anchor: LocalDate = LocalDate.of(2026, 11, 1)) = BudgetSchedule(PeriodType.MONTHLY, anchor)

    private fun budget(
        name: String,
        limitRupees: Long = 8_000,
        schedule: BudgetSchedule = monthly(),
        counting: BudgetCounting = BudgetCounting.Auto(),
    ): Budget = blocking { kit.budgets.create(BudgetDraft(name, schedule, Paise(limitRupees * 100), counting)) }

    private fun category(name: String): Category =
        blocking {
            kit.categories.create(
                null,
                CategoryKind.EXPENSE,
                CategoryDraft(name, CategoryColour.OLIVE, CategoryIcon.Symbol("shopping_cart")),
            )
        }

    /** An expense of [lines] (rupees by category) on [at] (default 10 Nov), optionally assigned to [budgetIds]. */
    private fun spend(
        title: String,
        vararg lines: Pair<Long, Category?>,
        at: Instant = ist(2026, 11, 10),
        budgetIds: Set<BudgetId>? = null,
    ): TransactionId =
        blocking {
            val total = lines.sumOf { it.first }
            kit.transactions
                .create(
                    TransactionDraft(
                        TransactionType.EXPENSE,
                        Paise(total * 100),
                        at,
                        checkNotNull(account),
                        title = title,
                        lines =
                            lines.map { (rupees, category) ->
                                LineDraft(amount = Paise(rupees * 100), categoryId = category?.meta?.id)
                            },
                        budgetIds = budgetIds,
                    ),
                ).transaction.meta.id
        }

    private var navController: NavHostController? = null

    private fun show() {
        compose.setContent {
            val navController = rememberNavController()
            this.navController = navController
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

    private fun has(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    private fun hasDescription(text: String) =
        compose.onAllNodesWithContentDescription(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    private fun awaitText(text: String) =
        awaitMain {
            compose.waitForIdle()
            has(text)
        }

    private fun awaitGone(text: String) =
        awaitMain {
            compose.waitForIdle()
            !has(text)
        }

    /** Waits until the control described [description] is [enabled]: the stepper's own sign that a step has landed. */
    private fun awaitEnabled(
        description: String,
        enabled: Boolean,
    ) = awaitMain {
        compose.waitForIdle()
        val config = compose.onNodeWithContentDescription(description).fetchSemanticsNode().config
        config.contains(SemanticsProperties.Disabled) != enabled
    }

    private fun awaitDescription(text: String) =
        awaitMain {
            compose.waitForIdle()
            hasDescription(text)
        }

    private fun awaitNoDescription(text: String) =
        awaitMain {
            compose.waitForIdle()
            !hasDescription(text)
        }

    /** The Budgets tab, then the detail of the budget named [name]; waits for its hero caption. */
    private fun openDetail(
        name: String,
        awaiting: String = "of ₹",
    ) {
        compose.tab("Budgets").performClick()
        awaitText(name)
        compose.onNodeWithText(name).performClick()
        awaitMain {
            compose.waitForIdle()
            compose.onAllNodes(hasText(awaiting, substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun tap(text: String) = compose.onNodeWithText(text).performClick()

    private fun tapDescribed(description: String) = compose.onNodeWithContentDescription(description).performClick()

    private fun pins(): List<BudgetId> =
        blocking {
            BudgetSettingKeys.parseHomeIds(kit.settings.get(BudgetSettingKeys.HOME_BUDGET_IDS))
        }

    private fun settingRows(): List<AuditAction> =
        blocking { kit.trailOf("app_setting", BudgetSettingKeys.HOME_BUDGET_IDS) }.map { it.action }

    // --- opening it from the list

    @Test
    fun `tapping a row opens the detail with the name, the period, the spent hero, its caption and the facts`() {
        start()
        val groceries = category("Groceries")
        val household = blocking { kit.tags.create("household") }
        budget(
            "Groceries",
            counting = BudgetCounting.Auto(BudgetScope(setOf(groceries.meta.id), setOf(household.meta.id))),
        )
        spend("Big Basket", 6_500L to groceries)
        show()

        openDetail("Groceries")

        compose.onNodeWithText("Nov 1 – Nov 30, 2026").assertIsDisplayed()
        compose.onNodeWithText("₹6,500.00").assertIsDisplayed()
        compose.onNodeWithText("of ₹8,000.00 · ₹1,500.00 left").assertIsDisplayed()
        compose.onNodeWithText("Monthly, from the 1st").assertIsDisplayed()
        compose.onNodeWithText("Groceries, household").assertIsDisplayed()
        compose.onNodeWithText("80%").assertIsDisplayed()
        compose.onNodeWithText("₹166.66 a day").assertIsDisplayed()
        compose.onNodeWithText("Alert reached").assertIsDisplayed()
    }

    @Test
    fun `the list shows what counts, an itemised expense at its counted part, and the amounts add up to the hero`() {
        start()
        val groceries = category("Groceries")
        val household = category("Household")
        budget("Groceries", counting = BudgetCounting.Auto(BudgetScope(setOf(groceries.meta.id))))
        spend("Big Basket", 6_500L to groceries)
        spend("Mart", 1_200L to groceries, 800L to household)
        show()

        openDetail("Groceries")

        compose.onNodeWithText("₹7,700.00").assertIsDisplayed()
        compose.onNodeWithText("This period · 2 transactions").assertIsDisplayed()
        compose.onNode(hasContentDescription("Big Basket, Groceries, Cash, Expense, ₹6,500.00")).assertIsDisplayed()
        compose
            .onNode(
                hasContentDescription("Mart, 2 items, Cash, Expense, ₹1,200.00, of ₹2,000.00"),
            ).assertIsDisplayed()
    }

    // --- a transaction from the list: delete, Undo

    @Test
    fun `deleting a transaction from its detail returns here with Undo, the hero drops, and Undo restores it`() {
        start()
        val groceries = category("Groceries")
        budget("Groceries", counting = BudgetCounting.Auto(BudgetScope(setOf(groceries.meta.id))))
        val big = spend("Big Basket", 6_500L to groceries)
        spend("Milk", 1_000L to groceries)
        show()
        openDetail("Groceries")
        compose.onNodeWithText("₹7,500.00").assertIsDisplayed()

        compose.onNode(hasContentDescription("Big Basket", substring = true)).performClick()
        awaitText(DETAIL_MARKER)
        tap("Delete")
        awaitText("Transaction deleted")
        awaitText("₹1,000.00")

        compose.onNodeWithText("Undo").assertIsDisplayed()
        awaitNoDescription("Big Basket")
        compose.onNodeWithText("This period · 1 transaction").assertIsDisplayed()

        tap("Undo")
        awaitText("₹7,500.00")

        awaitDescription("Big Basket")
        blocking { kit.trailOf("ledger_transaction", big.value) }.map { it.action } shouldBe
            listOf(AuditAction.CREATE, AuditAction.DELETE, AuditAction.RESTORE)
        awaitGone("Transaction deleted")
    }

    // --- the periods

    @Test
    fun `back shows last month with its old limit after an edit this month, forward returns, and is disabled now`() {
        start()
        val sep = monthly(LocalDate.of(2026, 9, 1))
        val food = budget("Food", limitRupees = 8_000, schedule = sep)
        spend("October shop", 5_000L to null, at = ist(2026, 10, 5))
        blocking {
            kit.budgets.edit(
                food.meta.id,
                BudgetEdit("Food", Paise(900_000), food.scope, 8_000),
                LocalDate.of(2026, 11, 22),
            )
        }
        show()
        openDetail("Food")
        compose.onNodeWithText("of ₹9,000.00 · ₹9,000.00 left").assertIsDisplayed()
        compose.onNodeWithContentDescription("Next period").assertIsNotEnabled()

        tapDescribed("Previous period")
        awaitEnabled("Next period", enabled = true)

        compose.onAllNodesWithText("Oct 1 – Oct 31, 2026").fetchSemanticsNodes().size shouldBe 1
        compose.onAllNodesWithText("of ₹8,000.00 · ₹3,000.00 left").fetchSemanticsNodes().size shouldBe 1
        awaitDescription("October shop")

        tapDescribed("Next period")
        awaitEnabled("Next period", enabled = false)
        compose.onNodeWithText("Nov 1 – Nov 30, 2026").assertIsDisplayed()
        compose.onNodeWithText("of ₹9,000.00 · ₹9,000.00 left").assertIsDisplayed()
    }

    @Test
    fun `a past period from Past periods opens that period, and the first period has nothing before it`() {
        start()
        budget("Food", schedule = monthly(LocalDate.of(2026, 9, 1)))
        show()
        openDetail("Food")
        compose.onNodeWithText("Past periods").assertIsDisplayed()

        tap("Sep 1 – Sep 30, 2026")
        // September is the first period, so there is nothing before it and "Past periods" goes.
        awaitGone("Past periods")
        awaitEnabled("Previous period", enabled = false)

        compose.onNodeWithText("Sep 1 – Sep 30, 2026").assertIsDisplayed()
        compose.onNodeWithContentDescription("Previous period").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Next period").assertIsEnabled()
    }

    @Test
    fun `a yearly budget steps a year at a time`() {
        start()
        budget("FY", schedule = BudgetSchedule(PeriodType.YEARLY, LocalDate.of(2025, 4, 1)))
        show()
        openDetail("FY")
        compose.onNodeWithText("Apr 1, 2026 – Mar 31, 2027").assertIsDisplayed()
        compose.onNodeWithText("Yearly, from Apr 1").assertIsDisplayed()

        tapDescribed("Previous period")
        // The first year has no year before it, so "Past periods" (which also lists it now) goes.
        awaitGone("Past periods")

        compose.onNodeWithText("Apr 1, 2025 – Mar 31, 2026").assertIsDisplayed()
        compose.onNodeWithContentDescription("Previous period").assertIsNotEnabled()
    }

    @Test
    fun `a no-end budget has no chevrons, no swipe, no past periods and no daily pace`() {
        start()
        budget("Goa", schedule = BudgetSchedule(PeriodType.NONE, LocalDate.of(2026, 11, 1)))
        show()
        openDetail("Goa")

        compose.onNodeWithText("Since Nov 1, 2026").assertIsDisplayed()
        compose.onNodeWithText("No end, since Nov 1, 2026").assertIsDisplayed()
        has("Past periods") shouldBe false
        has("Daily pace") shouldBe false
        compose.onAllNodesWithContentDescription("Previous period").fetchSemanticsNodes().size shouldBe 0
        compose.onAllNodesWithContentDescription("Next period").fetchSemanticsNodes().size shouldBe 0
        compose.onNodeWithTag(HeaderTags.HEADER).performTouchInput { swipeLeft() }
        compose.onNodeWithTag(HeaderTags.HEADER).performTouchInput { swipeRight() }
        compose.waitForIdle()
        compose.onNodeWithText("Since Nov 1, 2026").assertIsDisplayed()
    }

    @Test
    fun `a fixed-range budget has no stepper either`() {
        start()
        budget(
            "Trip",
            schedule = BudgetSchedule(PeriodType.CUSTOM, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 31)),
        )
        show()
        openDetail("Trip")

        compose.onAllNodesWithText("Nov 1 – Dec 31, 2026").fetchSemanticsNodes().size shouldBe 2
        compose.onAllNodesWithContentDescription("Previous period").fetchSemanticsNodes().size shouldBe 0
        has("Past periods") shouldBe false
    }

    // --- manual budgets

    @Test
    fun `a manual budget lists exactly the transactions assigned to it at their whole amounts`() {
        start()
        val goa = budget("Goa", counting = BudgetCounting.Manual)
        spend("Flights", 1_000L to null, budgetIds = setOf(goa.meta.id))
        spend("Hotel", 500L to null, budgetIds = setOf(goa.meta.id))
        spend("Groceries run", 7_000L to null)
        show()

        openDetail("Goa")

        compose.onNodeWithText("₹1,500.00").assertIsDisplayed()
        compose.onNodeWithText("This period · 2 transactions").assertIsDisplayed()
        awaitDescription("Flights")
        hasDescription("Hotel") shouldBe true
        hasDescription("Groceries run") shouldBe false
        compose.onNodeWithText("Transactions you add to it").assertIsDisplayed()
    }

    @Test
    fun `a manual budget with nothing assigned says where to add them and has no picker`() {
        start()
        budget("Goa", counting = BudgetCounting.Manual)
        spend("Groceries run", 7_000L to null)
        show()

        openDetail("Goa")

        compose.onNodeWithText("Add transactions to this budget from the transaction form").assertIsDisplayed()
        has("No transactions in this period") shouldBe false
        hasDescription("Groceries run") shouldBe false
    }

    // --- a budget that is not there

    @Test
    fun `a link to a budget that does not exist returns to the list, which says so`() {
        start()
        budget("Groceries")
        show()
        compose.tab("Budgets").performClick()
        awaitText("Groceries")

        compose.runOnUiThread { checkNotNull(navController).navigate(Routes.budgetDetail("no-such-budget")) }
        awaitText("That budget no longer exists")

        compose.onNodeWithText("Groceries").assertIsDisplayed()
        has("Archive") shouldBe false
    }

    @Test
    fun `a budget deleted while its detail was open returns to the list, which says so, once the detail resumes`() {
        start()
        val groceries = budget("Groceries")
        show()
        openDetail("Groceries")

        // The form it opens finds the budget gone and pops; the detail resumes, reads again and leaves.
        blocking { kit.budgets.delete(groceries.meta.id) }
        tap("Edit")
        awaitText("That budget no longer exists")
        // The message can show a moment before the list has re-read and drawn its empty state: wait for it.
        awaitText("No budgets yet")

        has("Archive") shouldBe false
    }

    // --- archive and unarchive

    @Test
    fun `Archive from the detail returns to the list with the row in Archived, whose detail offers Unarchive only`() {
        start()
        val groceries = budget("Groceries")
        show()
        openDetail("Groceries")

        tap("Archive")
        awaitText("Archived (1)")

        compose.onNodeWithText("Archived (1)").performClick()
        awaitText("Groceries")
        compose.onNodeWithText("Groceries").performClick()
        awaitText("Unarchive")

        has("Archive") shouldBe false
        has("Edit") shouldBe false
        compose.onAllNodesWithContentDescription("More options").fetchSemanticsNodes().size shouldBe 0
        blocking { kit.trailOf("budget", groceries.meta.id.value) }.map { it.action } shouldBe
            listOf(AuditAction.CREATE, AuditAction.ARCHIVE)

        tap("Unarchive")
        awaitText("Archive")
        has("Unarchive") shouldBe false
        blocking { kit.trailOf("budget", groceries.meta.id.value) }.map { it.action } shouldBe
            listOf(AuditAction.CREATE, AuditAction.ARCHIVE, AuditAction.UNARCHIVE)
    }

    // --- pin to Home

    @Test
    fun `Show on Home appends the budget to the end of the pins, and the item then reads Remove from Home`() {
        start()
        val first = budget("First")
        val second = budget("Second")
        blocking { kit.budgets.setShownOnHome(first.meta.id, true) }
        show()
        openDetail("Second")

        tapDescribed("More options")
        tap("Show on Home")
        awaitMain {
            compose.waitForIdle()
            pins().size == 2
        }

        pins() shouldBe listOf(first.meta.id, second.meta.id)
        tapDescribed("More options")
        awaitText("Remove from Home")
        has("Show on Home") shouldBe false
    }

    @Test
    fun `Remove from Home removes only that budget and keeps the others in order, with one audited row per change`() {
        start()
        val budgets = listOf("A", "B", "C").map { budget(it) }
        budgets.forEach { blocking { kit.budgets.setShownOnHome(it.meta.id, true) } }
        show()
        openDetail("B")
        val rows = settingRows().size

        tapDescribed("More options")
        tap("Remove from Home")
        awaitMain {
            compose.waitForIdle()
            pins().size == 2
        }

        pins() shouldBe listOf(budgets[0].meta.id, budgets[2].meta.id)
        settingRows().size shouldBe rows + 1
        settingRows().last() shouldBe AuditAction.UPDATE
    }

    @Test
    fun `with six budgets on Home, Show on Home is disabled with its reason and nothing is written`() {
        start()
        val others = (1..6).map { budget("Other $it") }
        others.forEach { blocking { kit.budgets.setShownOnHome(it.meta.id, true) } }
        budget("Mine")
        show()
        openDetail("Mine")
        val rows = settingRows().size

        tapDescribed("More options")

        compose.onNode(hasText("Show on Home")).assertIsNotEnabled()
        compose.onNodeWithText("Up to 6 budgets on Home").assertIsDisplayed()
        compose.onNode(hasText("Show on Home")).performClick()
        compose.waitForIdle()
        pins() shouldBe others.map { it.meta.id }
        settingRows().size shouldBe rows
    }

    @Test
    fun `archiving a budget that is on Home removes it from the pins`() {
        start()
        val mine = budget("Mine")
        val other = budget("Other")
        blocking {
            kit.budgets.setShownOnHome(mine.meta.id, true)
            kit.budgets.setShownOnHome(other.meta.id, true)
        }
        show()
        openDetail("Mine")

        tap("Archive")
        awaitText("Archived (1)")

        pins() shouldBe listOf(other.meta.id)
    }
}
