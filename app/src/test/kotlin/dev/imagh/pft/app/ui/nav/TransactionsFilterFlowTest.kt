package dev.imagh.pft.app.ui.nav

import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import dev.imagh.pft.app.data.PftDatabase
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
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.ledger.account.Account
import dev.imagh.pft.ledger.account.AccountDraft
import dev.imagh.pft.ledger.account.AccountType
import dev.imagh.pft.ledger.category.Category
import dev.imagh.pft.ledger.category.CategoryColour
import dev.imagh.pft.ledger.category.CategoryDraft
import dev.imagh.pft.ledger.category.CategoryKind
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

/**
 * The Transactions tab's filters end to end (slice C C5c): real in-memory Room through [PftNavHost] with a fixed clock
 * ("now" is 2026-11-15 10:00 in `Asia/Kolkata`). A Groceries filter on the itemised Rs 2,000 transaction shows it and
 * a banner expense of Rs 1,200 (a category filter counts the matching lines), a chip per filter whose X removes only
 * its own filter, the all-clear X, and the filter survives a tab switch and back.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h2400dp-xxhdpi")
class TransactionsFilterFlowTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val database: PftDatabase = TestDatabase.create()
    private val kit = RoomTestKit(database)
    private val now = Clock.fixed(ist(2026, 11, 15, 10), RoomTestKit.ZONE)
    private var controller: NavHostController? = null

    @After
    fun closeDatabase() = database.closeWhenIdle()

    private fun showHost() {
        compose.setContent {
            val navController = rememberNavController()
            controller = navController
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

    private fun awaitDescription(text: String) =
        awaitMain {
            compose.waitForIdle()
            compose.onAllNodesWithContentDescription(text, substring = true).fetchSemanticsNodes().isNotEmpty()
        }

    private fun awaitNoDescription(text: String) =
        awaitMain {
            compose.waitForIdle()
            compose.onAllNodesWithContentDescription(text, substring = true).fetchSemanticsNodes().isEmpty()
        }

    private fun countOf(description: String) =
        compose.onAllNodesWithContentDescription(description).fetchSemanticsNodes().size

    private fun spend(
        at: Instant,
        title: String,
        vararg lines: Pair<Long, Category>,
    ) = runBlocking {
        kit.transactions.create(
            TransactionDraft(
                TransactionType.EXPENSE,
                Paise(rs(lines.sumOf { it.first })),
                at,
                bank.meta.id,
                title = title,
                lines =
                    lines.map { (rupees, category) ->
                        LineDraft(amount = Paise(rs(rupees)), categoryId = category.meta.id)
                    },
            ),
        )
    }

    private lateinit var bank: Account
    private lateinit var groceries: Category
    private lateinit var dining: Category

    /** The itemised Rs 2,000 "Big Shop" (Rs 1,200 Groceries, Rs 800 Dining), a Rs 300 "Metro" and a Rs 5,000 "Pay". */
    private fun seed() {
        runBlocking {
            kit.initialise()
            bank = kit.accounts.create(AccountDraft("HDFC", AccountType.BANK, Paise(rs(10_000))))
            groceries =
                kit.categories.create(null, CategoryKind.EXPENSE, CategoryDraft("Groceries", CategoryColour.CORAL))
            dining = kit.categories.create(null, CategoryKind.EXPENSE, CategoryDraft("Dining", CategoryColour.CORAL))
            val salary = kit.categories.create(null, CategoryKind.INCOME, CategoryDraft("Salary", CategoryColour.SLATE))
            kit.transactions.create(
                TransactionDraft(
                    TransactionType.INCOME,
                    Paise(rs(5_000)),
                    ist(2026, 11, 13, 8),
                    bank.meta.id,
                    title = "Pay",
                    lines = listOf(LineDraft(amount = Paise(rs(5_000)), categoryId = salary.meta.id)),
                ),
            )
        }
        spend(ist(2026, 11, 14, 9), "Big Shop", 1_200L to groceries, 800L to dining)
        spend(ist(2026, 11, 14, 12), "Metro", 300L to dining)
    }

    private fun openTransactions() {
        compose.tab("Transactions").performClick()
        awaitDescription("Big Shop")
    }

    private fun applyFilters(vararg choose: String) {
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Filters").performClick()
        awaitText("Apply")
        choose.forEach { compose.onNodeWithText(it).performClick() }
        compose.onNodeWithText("Apply").performClick()
        compose.waitForIdle()
    }

    @Test
    fun `a Groceries filter shows the itemised transaction and a banner expense of 1,200 rupees`() {
        seed()
        showHost()
        openTransactions()
        countOf("Expense, ₹2,300.00") shouldBe 1

        applyFilters("Groceries")

        awaitDescription("Expense, ₹1,200.00")
        awaitNoDescription("Metro")
        countOf("Big Shop, 2 items, HDFC, Expense, ₹2,000.00") shouldBe 1
        countOf("Pay") shouldBe 0
        countOf("Expense, ₹2,300.00") shouldBe 0
        // The banner's net and the day's total both follow the filter: only the matching lines count.
        countOf("Net, minus ₹1,200.00") shouldBe 2
        countOf("Remove filter: Groceries") shouldBe 1
    }

    @Test
    fun `the X on one chip removes only that filter, and the all-clear X removes the rest`() {
        seed()
        showHost()
        openTransactions()
        applyFilters("Groceries", "Expense")
        awaitDescription("Remove filter: Expense")
        countOf("Remove filter: Groceries") shouldBe 1

        compose.onNodeWithContentDescription("Remove filter: Groceries").performClick()
        awaitNoDescription("Remove filter: Groceries")

        countOf("Remove filter: Expense") shouldBe 1
        awaitDescription("Metro")
        countOf("Pay") shouldBe 0

        compose.onNodeWithContentDescription("Clear all filters").performClick()
        awaitDescription("Pay")
        countOf("Clear all filters") shouldBe 0
        countOf("Remove filter: Expense") shouldBe 0
        countOf("Expense, ₹2,300.00") shouldBe 1
    }

    @Test
    fun `the filter survives a tab switch and back, and the sheet opens on it`() {
        seed()
        showHost()
        openTransactions()
        applyFilters("Groceries")
        awaitDescription("Expense, ₹1,200.00")

        compose.tab("Accounts").performClick()
        awaitText("HDFC")
        compose.tab("Transactions").performClick()
        awaitDescription("Big Shop")

        countOf("Remove filter: Groceries") shouldBe 1
        countOf("Metro") shouldBe 0
        countOf("Expense, ₹1,200.00") shouldBe 1
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Filters").performClick()
        awaitText("Apply")
        compose.onNodeWithText("Groceries").assertIsSelected()
    }

    @Test
    fun `a filter that matches nothing says so under the banner, and clearing brings the rows back`() {
        seed()
        showHost()
        openTransactions()

        applyFilters("Transfer")

        awaitText("No transactions match these filters")
        compose.onAllNodesWithText("No transactions this month").fetchSemanticsNodes().size shouldBe 0
        compose.onNodeWithContentDescription("Clear all filters").performClick()
        awaitDescription("Big Shop")
        compose.onAllNodesWithText("No transactions match these filters").fetchSemanticsNodes().size shouldBe 0
    }

    @Test
    fun `a title filter finds rows by their title`() {
        seed()
        showHost()
        openTransactions()
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Filters").performClick()
        awaitText("Apply")

        compose
            .onNode(hasSetTextAction() and hasText("Title contains"))
            .performTextReplacement("metro")
        compose.onNodeWithText("Apply").performClick()
        awaitDescription("Metro, Dining, HDFC, Expense, ₹300.00")

        countOf("Big Shop") shouldBe 0
        countOf("Remove filter: Title: metro") shouldBe 1
    }

    private fun applySort(vararg choose: String) {
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Sort").performClick()
        awaitText("Apply")
        choose.forEach { compose.onNodeWithText(it).performClick() }
        compose.onNodeWithText("Apply").performClick()
        compose.waitForIdle()
    }

    /** [titles] ordered by where their rows sit, top of the screen first. */
    private fun rowOrder(vararg titles: String): List<String> =
        titles.sortedBy {
            compose
                .onAllNodesWithContentDescription(it, substring = true)[0]
                .fetchSemanticsNode()
                .positionInRoot.y
        }

    private fun awaitNoText(text: String) =
        awaitMain {
            compose.waitForIdle()
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty()
        }

    private fun openSortSheet() {
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Sort").performClick()
        awaitText("Apply")
    }

    @Test
    fun `Amount smallest first orders the month's rows by amount, drops the day headers, and survives a tab switch`() {
        seed()
        // Rs 50, the oldest and the smallest: newest first puts it last, smallest first puts it first.
        spend(ist(2026, 11, 10, 8), "Tiny", 50L to dining)
        showHost()
        openTransactions()
        rowOrder("Metro", "Big Shop", "Pay", "Tiny") shouldBe listOf("Metro", "Big Shop", "Pay", "Tiny")
        countOf("Expense, ₹2,350.00") shouldBe 1
        compose.onAllNodesWithText("Yesterday").fetchSemanticsNodes().size shouldBe 1

        applySort("Amount", "Ascending")
        awaitNoText("Yesterday")
        awaitDescription("Big Shop")

        rowOrder("Metro", "Big Shop", "Pay", "Tiny") shouldBe listOf("Tiny", "Metro", "Big Shop", "Pay")
        // Totals do not change with the order.
        countOf("Expense, ₹2,350.00") shouldBe 1

        compose.tab("Accounts").performClick()
        awaitText("HDFC")
        compose.tab("Transactions").performClick()
        awaitDescription("Big Shop")

        rowOrder("Metro", "Big Shop", "Pay", "Tiny") shouldBe listOf("Tiny", "Metro", "Big Shop", "Pay")
        compose.onAllNodesWithText("Yesterday").fetchSemanticsNodes().size shouldBe 0
        openSortSheet()
        compose.onNodeWithText("Amount").assertIsSelected()
        compose.onNodeWithText("Ascending").assertIsSelected()
    }

    @Test
    fun `Amount largest first puts the income first, and Clear brings Date newest first back`() {
        seed()
        showHost()
        openTransactions()

        applySort("Amount")
        awaitNoText("Yesterday")
        awaitDescription("Big Shop")

        rowOrder("Metro", "Big Shop", "Pay") shouldBe listOf("Pay", "Big Shop", "Metro")

        openSortSheet()
        compose.onNodeWithText("Clear").performClick()
        compose.onNodeWithText("Apply").performClick()
        awaitText("Yesterday")
        awaitDescription("Big Shop")

        rowOrder("Pay", "Big Shop", "Metro") shouldBe listOf("Metro", "Big Shop", "Pay")
    }
}
