package dev.imagh.pft.app.ui.nav

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.navigation.NavHostController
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
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.ledger.category.Category
import dev.imagh.pft.ledger.loan.LoanDraft
import dev.imagh.pft.ledger.transaction.LineDraft
import dev.imagh.pft.ledger.transaction.TransactionDraft
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.TransferDraft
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
 * Home, the dashboard, end to end (slice C C4d): real in-memory Room through [PftNavHost] with a fixed clock
 * ("now" is 2026-11-15 10:00 in `Asia/Kolkata`). The balance card, the four quick actions and the form they open,
 * the five newest entries under day headers with no totals, "See all", the empty state, and a row tap.
 *
 * Every test that comes back to Home writes a probe row first and waits for it on Home: Home reads again on every
 * resume after the first, and a test must not end (and close the database) while that read is in flight.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h1400dp-xxhdpi")
class HomeFlowTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val database: PftDatabase = TestDatabase.create()
    private val kit = RoomTestKit(database)
    private val world = QueryWorld(kit)
    private val now = Clock.fixed(ist(2026, 11, 15, 10), RoomTestKit.ZONE)
    private var controller: NavHostController? = null

    /** How many times the app asked for the clock; with only Home on screen, that is one per Home read. */
    private var clockAsked = 0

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
                    clock = {
                        clockAsked++
                        now
                    },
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
            compose.onAllNodesWithContentDescription(text).fetchSemanticsNodes().isNotEmpty()
        }

    /** The nodes whose whole description is [text]: a hero must not match the row that ends with its figure. */
    private fun described(text: String) = compose.onAllNodesWithContentDescription(text)

    /** Budget words other than the Budgets quick action's own label (D4h), which is always there. */
    private fun budgetWords() =
        compose
            .onAllNodes(hasText("budget", substring = true, ignoreCase = true) and !hasText("Budgets"))
            .fetchSemanticsNodes()
            .size shouldBe 0

    private fun count(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().size

    private fun quickAction(label: String) = compose.onNode(hasText(label) and hasClickAction())

    private fun save() = compose.onNodeWithText("Save").performClick()

    private fun type(
        label: String,
        text: String,
    ) = compose.onNodeWithText(label).performTextInput(text)

    private fun choose(
        field: String,
        choice: String,
    ) {
        compose.onNodeWithContentDescription(field, substring = true).performClick()
        awaitText(choice)
        compose.onNodeWithText(choice).performClick()
        compose.waitForIdle()
    }

    private fun spend(
        at: Instant,
        rupees: Long,
        title: String,
        category: Category = world.groceries,
    ) = runBlocking {
        kit.transactions.create(
            TransactionDraft(
                TransactionType.EXPENSE,
                Paise(rs(rupees)),
                at,
                world.bank.meta.id,
                title = title,
                lines = listOf(LineDraft(amount = Paise(rs(rupees)), categoryId = category.meta.id)),
            ),
        )
    }

    private fun earn(
        at: Instant,
        rupees: Long,
        title: String,
    ) = runBlocking {
        kit.transactions.create(
            TransactionDraft(
                TransactionType.INCOME,
                Paise(rs(rupees)),
                at,
                world.bank.meta.id,
                title = title,
                lines = listOf(LineDraft(amount = Paise(rs(rupees)), categoryId = world.salary.meta.id)),
            ),
        )
    }

    /** Five entries over four days, plus two that "recent" leaves out: the sixth newest and an October one. */
    private fun seedRecent() =
        runBlocking {
            world.start()
            spend(ist(2026, 11, 15, 9), 486, "Big Basket")
            earn(ist(2026, 11, 14, 18), 1_000, "Refund")
            spend(ist(2026, 11, 14, 8), 200, "Metro", world.travel)
            kit.transfers.create(
                TransferDraft(world.bank.meta.id, world.savings.meta.id, Paise(rs(5_000)), ist(2026, 11, 12, 11)),
            )
            spend(ist(2026, 11, 3, 9), 40, "Chai")
            spend(ist(2026, 11, 1, 9), 50, "Sixth newest")
            spend(ist(2026, 10, 20, 20), 300, "Old Cinema", world.dining)
        }

    /** A one-rupee row newer than every seeded one, written while away from Home so its read on return shows it. */
    private fun writeProbe() = spend(ist(2026, 11, 15, 9, 30), 1, "Probe", world.travel)

    /** Waits for the probe on Home: the read that shows it began after it was written, so none is still in flight. */
    private fun awaitProbe() = awaitDescription("Probe, Travel, HDFC, Expense, ₹1.00")

    private fun assertMode(selected: String) {
        listOf("Expense", "Income", "Transfer").forEach { label ->
            val segment = compose.onNode(isSelectable() and hasText(label))
            if (label == selected) segment.assertIsSelected() else segment.assertIsNotSelected()
        }
    }

    // --- Reads

    @Test
    fun `Home reads once when it starts, because the first resume is covered by the read at creation`() {
        runBlocking { world.start() }

        showHost()
        compose.waitForIdle()

        clockAsked shouldBe 1
    }

    // --- The card

    @Test
    fun `the balance card shows this month's spend as the hero and In and Out as words with amounts`() {
        seedRecent()
        showHost()

        compose.onNodeWithText("Household · November").assertExists()
        // 486 + 200 + 40 + 50 spent this month; the October entry and the transfer are in neither figure.
        described("Expense, ₹776.00").fetchSemanticsNodes().size shouldBe 1
        compose.onNode(hasText("In") and hasText("₹1,000.00")).assertExists()
        compose.onNode(hasText("Out") and hasText("₹776.00")).assertExists()
        budgetWords()
        compose.selectedTabs() shouldBe listOf("Home")
    }

    // --- Quick actions

    @Test
    fun `the quick actions are Expense, Income, Transfer and Budgets last`() {
        runBlocking { world.start() }
        showHost()

        val labels =
            compose
                .onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
                .fetchSemanticsNodes()
                .sortedWith(compareBy({ it.boundsInRoot.top }, { it.boundsInRoot.left }))
                .map { node ->
                    node.config
                        .getOrNull(SemanticsProperties.Text)
                        .orEmpty()
                        .joinToString { it.text }
                }.filter { it in listOf("Expense", "Income", "Transfer", "Budgets") }
        labels shouldBe listOf("Expense", "Income", "Transfer", "Budgets")
    }

    @Test
    fun `Budgets selects the Budgets tab`() {
        runBlocking { world.start() }
        showHost()

        compose
            .onNode(
                hasText("Budgets") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button),
            ).performClick()
        awaitText("No budgets yet")

        compose.selectedTabs() shouldBe listOf("Budgets")
    }

    @Test
    fun `Expense opens the form as an expense and Back returns to Home with its tab bar`() {
        runBlocking { world.start() }
        showHost()
        writeProbe()

        quickAction("Expense").performClick()
        compose.awaitAmountField()

        assertMode("Expense")
        compose.tabCount() shouldBe 0
        compose.onNodeWithContentDescription("Back").performClick()
        awaitProbe()
        compose.tabCount() shouldBe 5
    }

    @Test
    fun `Income opens the form as an income`() {
        runBlocking { world.start() }
        showHost()
        writeProbe()

        quickAction("Income").performClick()
        compose.awaitAmountField()

        assertMode("Income")
        compose.onNodeWithContentDescription("Back").performClick()
        awaitProbe()
    }

    @Test
    fun `Transfer opens the form as a transfer`() {
        runBlocking { world.start() }
        showHost()
        writeProbe()

        quickAction("Transfer").performClick()
        awaitDescription("From account")

        assertMode("Transfer")
        compose.onNodeWithContentDescription("Back").performClick()
        awaitProbe()
    }

    @Test
    fun `saving an expense from Home returns to Home with the card and the recent list updated`() {
        runBlocking { world.start() }
        showHost()
        described("Expense, ₹0.00").fetchSemanticsNodes().size shouldBe 1

        quickAction("Expense").performClick()
        compose.awaitAmountField()
        compose.typeAmount("250")
        type("Title (optional)", "Lunch")
        choose("Account", "HDFC")
        choose("Category", "Groceries")
        save()
        awaitDescription("Lunch, Groceries, HDFC, Expense, ₹250.00")

        described("Expense, ₹250.00").fetchSemanticsNodes().size shouldBe 1
        compose.onNode(hasText("Out") and hasText("₹250.00")).assertExists()
        compose.onAllNodesWithText("Today").fetchSemanticsNodes().size shouldBe 1
        count("No transactions yet") shouldBe 0
        database.rowCount("ledger_transaction") shouldBe 1
        compose.tabCount() shouldBe 5
    }

    // --- Recent

    @Test
    fun `recent shows the newest five entries under their day headers, with no day totals`() {
        seedRecent()
        showHost()

        described("Big Basket, Groceries, HDFC, Expense, ₹486.00").fetchSemanticsNodes().size shouldBe 1
        described("Refund, Salary, HDFC, Income, ₹1,000.00").fetchSemanticsNodes().size shouldBe 1
        described("Metro, Travel, HDFC, Expense, ₹200.00").fetchSemanticsNodes().size shouldBe 1
        described("Transfer, HDFC → SBI, Transfer, ₹5,000.00").fetchSemanticsNodes().size shouldBe 1
        described("Chai, Groceries, HDFC, Expense, ₹40.00").fetchSemanticsNodes().size shouldBe 1
        compose.onAllNodesWithContentDescription("Sixth newest", substring = true).fetchSemanticsNodes().size shouldBe 0
        compose.onAllNodesWithContentDescription("Old Cinema", substring = true).fetchSemanticsNodes().size shouldBe 0
        count("Today") shouldBe 1
        count("Yesterday") shouldBe 1
        count("Nov 12, 2026") shouldBe 1
        count("Nov 3, 2026") shouldBe 1
        // The Transactions tab speaks "Net, ..." for a day total; Home's day headers have none.
        compose.onAllNodesWithContentDescription("Net", substring = true).fetchSemanticsNodes().size shouldBe 0
    }

    @Test
    fun `a converted purchase in recent shows the Converted to EMI chip once, and the hero leaves it out`() {
        runBlocking { world.start() }
        spend(ist(2026, 11, 15, 9), 486, "Big Basket")
        val phone = spend(ist(2026, 11, 15, 8), 1_200, "Phone", world.travel).transaction.meta.id
        runBlocking {
            val loan =
                kit.loans.create(
                    LoanDraft(
                        "HDFC Bank",
                        "Phone EMI",
                        emiAmount = Paise(rs(2_500)),
                        firstEmiDate = LocalDate.of(2026, 12, 5),
                    ),
                )
            kit.loanLinks.markConverted(phone, loan.meta.id)
        }
        showHost()

        described("Phone, Travel, HDFC, Expense, ₹1,200.00, Converted to EMI").fetchSemanticsNodes().size shouldBe 1
        described("Big Basket, Groceries, HDFC, Expense, ₹486.00").fetchSemanticsNodes().size shouldBe 1
        compose.onAllNodesWithText("Converted to EMI", useUnmergedTree = true).fetchSemanticsNodes().size shouldBe 1
        // 486 + 1,200 were written, but the converted purchase is not spending: the hero reads only the 486.
        described("Expense, ₹486.00").fetchSemanticsNodes().size shouldBe 1
    }

    @Test
    fun `See all selects the Transactions tab, showing this month`() {
        seedRecent()
        showHost()

        compose.onNodeWithText("See all").performClick()
        // Only the Transactions tab speaks a day's net, so this also says its read has finished.
        awaitDescription("Net, minus ₹486.00")

        compose.selectedTabs() shouldBe listOf("Transactions")
        compose.onNodeWithContentDescription("November 2026").assertIsSelected()
        compose.onNodeWithText("Household · November").assertDoesNotExist()
    }

    @Test
    fun `See all shows this month even when the Transactions tab was left on another month`() {
        seedRecent()
        showHost()
        compose.tab("Transactions").performClick()
        awaitDescription("Big Basket, Groceries, HDFC, Expense, ₹486.00")
        compose.onNodeWithContentDescription("October 2026").performClick()
        awaitDescription("Old Cinema, Dining, HDFC, Expense, ₹300.00")
        writeProbe()

        compose.tab("Home").performClick()
        awaitProbe()
        compose.onNodeWithText("See all").performClick()
        awaitDescription("Net, minus ₹487.00")

        compose.selectedTabs() shouldBe listOf("Transactions")
        compose.onNodeWithContentDescription("November 2026").assertIsSelected()
        compose.onNodeWithContentDescription("October 2026").assertIsNotSelected()
    }

    @Test
    fun `with no transactions the card shows zero and the recent list offers Add, which opens an expense`() {
        runBlocking { world.start() }
        showHost()

        described("Expense, ₹0.00").fetchSemanticsNodes().size shouldBe 1
        compose.onNode(hasText("In") and hasText("₹0.00")).assertExists()
        compose.onNodeWithText("Recent transactions").assertExists()
        compose.onNodeWithText("No transactions yet").assertExists()
        count("See all") shouldBe 0
        writeProbe()

        compose.onNodeWithText("Add transaction").performClick()
        compose.awaitAmountField()

        assertMode("Expense")
        compose.onNodeWithContentDescription("Back").performClick()
        awaitProbe()
    }

    // --- Rows

    @Test
    fun `a recent row opens its detail, Edit opens the form, and the new amount shows on Home after Save`() {
        runBlocking { world.start() }
        spend(ist(2026, 11, 15, 9), 250, "Lunch")
        showHost()

        described("Lunch, Groceries, HDFC, Expense, ₹250.00").onFirst().performClick()
        compose.editFromDetail()
        compose.retypeAmount("250.00", "300")
        save()
        compose.leaveDetail()
        awaitDescription("Lunch, Groceries, HDFC, Expense, ₹300.00")

        described("Lunch, Groceries, HDFC, Expense, ₹250.00").fetchSemanticsNodes().size shouldBe 0
        described("Expense, ₹300.00").fetchSemanticsNodes().size shouldBe 1
        database.rowCount("ledger_transaction") shouldBe 1
    }

    @Test
    @Config(qualifiers = "w393dp-h3000dp-xxhdpi")
    fun `an itemised recent entry opens in the form from its detail, and Back leaves both untouched`() {
        runBlocking { world.start() }
        runBlocking {
            kit.transactions.create(
                TransactionDraft(
                    TransactionType.EXPENSE,
                    Paise(rs(100)),
                    ist(2026, 11, 15, 8),
                    world.bank.meta.id,
                    title = "Split bill",
                    lines =
                        listOf(
                            LineDraft(amount = Paise(rs(60)), categoryId = world.groceries.meta.id),
                            LineDraft(amount = Paise(rs(40)), categoryId = world.dining.meta.id),
                        ),
                ),
            )
        }
        showHost()
        writeProbe()

        compose.onAllNodesWithContentDescription("Split bill", substring = true).onFirst().performClick()
        compose.editFromDetail()
        awaitText("Item 2 amount")

        compose.onAllNodesWithText("Edit entry").fetchSemanticsNodes().size shouldBe 1
        compose.onAllNodesWithText("Remaining ₹0.00").fetchSemanticsNodes().size shouldBe 1
        // Back leaves the form for the detail it was opened from, and Back again leaves that for Home.
        compose.onNodeWithContentDescription("Back").performClick()
        compose.leaveDetail()
        awaitProbe()

        compose.onAllNodesWithText("That transaction no longer exists").fetchSemanticsNodes().size shouldBe 0
        compose.tabCount() shouldBe 5
        database.rowCount("ledger_transaction") shouldBe 2
        database.rowCount("transaction_line") shouldBe 3
    }
}
