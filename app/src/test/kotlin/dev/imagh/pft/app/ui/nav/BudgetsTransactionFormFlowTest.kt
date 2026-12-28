package dev.imagh.pft.app.ui.nav

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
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
import dev.imagh.pft.budget.Budget
import dev.imagh.pft.budget.BudgetCounting
import dev.imagh.pft.budget.BudgetDraft
import dev.imagh.pft.budget.period.BudgetSchedule
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.account.AccountDraft
import dev.imagh.pft.ledger.account.AccountType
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
 * The "Budgets" field of the transaction form end to end (slice D D4g, plan BD16): real in-memory Room, the real
 * navigation host and the real services. A MANUAL budget is chosen on the form, counts the expense on the budget's
 * detail, keeps it through a change of title, and loses it when the choice is removed; one expense can be in two
 * budgets; the field is absent when no manual budget can take the expense. It asserts what is on screen and what is
 * persisted (the `budget_transaction` rows), never that anything was called. "Today" is 22 Nov 2026 in Kolkata.
 * It is its own class (not part of `BudgetsFlowTest`) because that one is at detekt's class-size limit.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h1400dp-xxhdpi")
class BudgetsTransactionFormFlowTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val database: PftDatabase = TestDatabase.create()
    private val kit = RoomTestKit(database)
    private val now = Clock.fixed(ist(2026, 11, 22, 10), RoomTestKit.ZONE)

    @After
    fun closeDatabase() = database.closeWhenIdle()

    private fun <T> blocking(block: suspend () -> T): T = runBlocking { block() }

    /** A budget on the default monthly schedule from 1 Nov, MANUAL when [counting] says so. */
    private fun budget(
        name: String,
        limitRupees: Long = 8_000,
        schedule: BudgetSchedule = BudgetSchedule(PeriodType.MONTHLY, LocalDate.of(2026, 11, 1)),
        counting: BudgetCounting = BudgetCounting.Auto(),
    ): Budget = blocking { kit.budgets.create(BudgetDraft(name, schedule, Paise(limitRupees * 100), counting)) }

    /** First-run setup and one account, Cash. */
    private fun start() {
        blocking {
            kit.initialise()
            kit.accounts.create(AccountDraft("Cash", AccountType.CASH, Paise(0)))
        }
    }

    private fun show() {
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
        awaitMain {
            compose.waitForIdle()
            compose.tabCount() == TAB_ORDER.size
        }
    }

    private fun openBudgets() {
        compose.tab("Budgets").performClick()
    }

    private fun awaitText(text: String) =
        awaitMain {
            compose.waitForIdle()
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }

    private fun saveForm() = compose.onNodeWithText("Save").performClick()

    // --- assigning transactions on the form (slice D D4g, plan BD16)

    /** Opens the Transactions tab's add form on an expense of [rupees] on Cash titled [title]. */
    private fun openAddForm(
        rupees: String,
        title: String,
    ) {
        compose.tab("Transactions").performClick()
        awaitMain {
            compose.waitForIdle()
            compose.onAllNodesWithContentDescription("Add transaction").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("Add transaction").performClick()
        compose.awaitAmountField()
        compose.typeAmount(rupees)
        chooseOnForm("Account", "Cash")
        compose.onNodeWithText("Title (optional)").performTextInput(title)
    }

    /** Opens the picker field [field] of the form (by its spoken label) and taps [choice] in its sheet. */
    private fun chooseOnForm(
        field: String,
        choice: String,
    ) {
        compose.onNodeWithContentDescription(field, substring = true).performClick()
        awaitText(choice)
        compose.onNodeWithText(choice).performClick()
        compose.waitForIdle()
    }

    /** The ids of the budgets every stored transaction is assigned to, sorted (the join table, whatever the state). */
    private fun assignedBudgetIds(): List<String> =
        database.openHelper.readableDatabase
            .query("SELECT budget_id FROM budget_transaction ORDER BY budget_id")
            .use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.getString(0)) } }

    private fun awaitAssigned(expected: List<String>) =
        awaitMain {
            compose.waitForIdle()
            assignedBudgetIds() == expected
        }

    /** Opens budget [name]'s detail from the Budgets tab and waits for [awaiting] to be on it. */
    private fun openDetail(
        name: String,
        awaiting: String,
    ) {
        openBudgets()
        awaitText(name)
        compose.onNodeWithText(name).performClick()
        awaitText(awaiting)
    }

    @Test
    fun `a Goa trip expense counts in it, keeps counting after a title change, and leaves when removed`() {
        start()
        val goa = budget("Goa trip", limitRupees = 40_000, counting = BudgetCounting.Manual)
        budget("Groceries cap")
        show()

        openAddForm("1200", "Flights")
        chooseOnForm("Budgets (optional)", "Goa trip")
        compose.onNodeWithText("Done").performClick()
        compose.waitForIdle()
        saveForm()
        awaitAssigned(listOf(goa.meta.id.value))

        openDetail("Goa trip", awaiting = "This period · 1 transaction")
        compose.onNodeWithText("₹1,200.00").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()

        // A title change on the form must keep the assignment: the form passes the stored set back.
        compose.tab("Transactions").performClick()
        awaitMain {
            compose.waitForIdle()
            compose.onAllNodesWithContentDescription("Flights", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onAllNodesWithContentDescription("Flights", substring = true)[0].performClick()
        compose.editFromDetail()
        compose.onNodeWithText("Title (optional)").performTextReplacement("Flights to Goa")
        saveForm()
        awaitMain {
            compose.waitForIdle()
            compose
                .onAllNodesWithContentDescription(
                    "Flights to Goa",
                    substring = true,
                ).fetchSemanticsNodes()
                .isNotEmpty()
        }
        assignedBudgetIds() shouldBe listOf(goa.meta.id.value)
        compose.onNodeWithContentDescription("Back").performClick()
        openDetail("Goa trip", awaiting = "This period · 1 transaction")
        compose.onNodeWithText("₹1,200.00").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()

        // Removing the budget on the form takes the expense out of its count.
        compose.tab("Transactions").performClick()
        awaitMain {
            compose.waitForIdle()
            compose
                .onAllNodesWithContentDescription(
                    "Flights to Goa",
                    substring = true,
                ).fetchSemanticsNodes()
                .isNotEmpty()
        }
        compose.onAllNodesWithContentDescription("Flights to Goa", substring = true)[0].performClick()
        compose.editFromDetail()
        compose.onNodeWithContentDescription("Budgets (optional)", substring = true).performClick()
        awaitText("Goa trip")
        compose.onNodeWithText("Goa trip").performClick()
        compose.onNodeWithText("Done").performClick()
        compose.waitForIdle()
        saveForm()
        awaitAssigned(emptyList())

        compose.onNodeWithContentDescription("Back").performClick()
        openDetail("Goa trip", awaiting = "Add transactions to this budget from the transaction form")
    }

    @Test
    fun `an expense assigned to two budgets counts in both, and the scope budget is not offered`() {
        start()
        val goa = budget("Goa trip", limitRupees = 40_000, counting = BudgetCounting.Manual)
        val wedding =
            budget(
                "Wedding",
                limitRupees = 90_000,
                schedule = BudgetSchedule(PeriodType.NONE, LocalDate.of(2026, 10, 1)),
                counting = BudgetCounting.Manual,
            )
        budget("Groceries cap")
        show()

        openAddForm("700", "Hotel")
        compose.onNodeWithContentDescription("Budgets (optional)", substring = true).performClick()
        awaitText("Goa trip")
        compose.onAllNodesWithText("Groceries cap").fetchSemanticsNodes().size shouldBe 0
        compose.onNodeWithText("Goa trip").performClick()
        compose.onNodeWithText("Wedding").performClick()
        compose.onNodeWithText("Done").performClick()
        compose.waitForIdle()
        saveForm()
        awaitAssigned(listOf(goa.meta.id.value, wedding.meta.id.value).sorted())

        openDetail("Goa trip", awaiting = "This period · 1 transaction")
        compose.onNodeWithText("₹700.00").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
        openDetail("Wedding", awaiting = "This period · 1 transaction")
        compose.onNodeWithText("₹700.00").assertIsDisplayed()
    }

    @Test
    fun `the Budgets field is on the form of an expense only when a manual budget can take it`() {
        start()
        budget("Groceries cap")
        show()

        openAddForm("100", "Tea")
        compose
            .onAllNodesWithContentDescription(
                "Budgets (optional)",
                substring = true,
            ).fetchSemanticsNodes()
            .size shouldBe
            0

        compose.onNodeWithContentDescription("Back").performClick()
        budget("Goa trip", counting = BudgetCounting.Manual)
        awaitMain {
            compose.waitForIdle()
            compose.onAllNodesWithContentDescription("Add transaction").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("Add transaction").performClick()
        compose.awaitAmountField()
        awaitMain {
            compose.waitForIdle()
            compose
                .onAllNodesWithContentDescription(
                    "Budgets (optional)",
                    substring = true,
                ).fetchSemanticsNodes()
                .isNotEmpty()
        }
    }
}
