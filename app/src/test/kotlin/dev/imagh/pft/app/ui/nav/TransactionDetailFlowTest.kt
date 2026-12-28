package dev.imagh.pft.app.ui.nav

import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
import dev.imagh.pft.budget.Budget
import dev.imagh.pft.budget.BudgetCounting
import dev.imagh.pft.budget.BudgetDraft
import dev.imagh.pft.budget.period.BudgetSchedule
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.ledger.transaction.LineDraft
import dev.imagh.pft.ledger.transaction.TransactionDraft
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.TransactionWithLines
import dev.imagh.pft.ledger.transaction.TransferDraft
import dev.imagh.pft.ledger.transaction.TxnSource
import dev.imagh.pft.ledger.transaction.TxnState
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
 * The transaction detail end to end (slice C C5a): real in-memory Room through [PftNavHost] with a fixed clock. A row
 * on Home or on the Transactions tab opens the detail (facts, source, bank reference, items, history, the actions
 * that apply, no tab bar); Edit and "Split into items" open the form and come back; Delete pops with Undo on the
 * screen it returns to, which restores the row with its items, or lets the delete stand when the Undo times out; an
 * unknown id says "no longer exists".
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h2000dp-xxhdpi")
class TransactionDetailFlowTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val database: PftDatabase = TestDatabase.create()
    private val kit = RoomTestKit(database)
    private val world = QueryWorld(kit)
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

    private fun has(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    private fun hasDescription(
        text: String,
        substring: Boolean = false,
    ) = compose.onAllNodesWithContentDescription(text, substring).fetchSemanticsNodes().isNotEmpty()

    private fun awaitText(text: String) =
        awaitMain {
            compose.waitForIdle()
            has(text)
        }

    private fun awaitNoText(text: String) =
        awaitMain {
            compose.waitForIdle()
            !has(text)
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

    private fun tap(text: String) = compose.onNodeWithText(text).performClick()

    private fun tapRow(description: String) =
        compose.onAllNodesWithContentDescription(description).onFirst().performClick()

    /** The text that is on the detail once its read has finished: who added it and where from. */
    private val loadedMarker = "Added by Akash on Pixel · Entered by hand"

    private val lunchRow = "Lunch, Groceries, HDFC, Gift, Trip, Expense, ₹250.00"
    private val shoppingRow = "Shopping, 2 items, HDFC, Expense, ₹500.00"
    private val probeRow = "Probe, Travel, HDFC, Expense, ₹1.00"

    private fun seedLunch(): TransactionWithLines =
        runBlocking {
            world.start()
            kit.transactions.create(
                TransactionDraft(
                    TransactionType.EXPENSE,
                    Paise(rs(250)),
                    ist(2026, 11, 15, 9),
                    world.bank.meta.id,
                    title = "Lunch",
                    description = "Weekly shop",
                    bankRef = "UTR12345",
                    lines = listOf(world.item(rs(250), world.groceries, world.trip, world.gift)),
                ),
            )
        }

    private fun seedShopping(): TransactionWithLines =
        runBlocking {
            world.start()
            kit.transactions.create(
                TransactionDraft(
                    TransactionType.EXPENSE,
                    Paise(rs(500)),
                    ist(2026, 11, 15, 9),
                    world.bank.meta.id,
                    title = "Shopping",
                    lines = listOf(world.item(rs(300), world.groceries), world.item(rs(200), world.dining)),
                ),
            )
        }

    /** Writes a one-rupee probe, so a screen that reads on return has something its read must show. */
    private fun writeProbe() =
        runBlocking {
            kit.transactions.create(
                TransactionDraft(
                    TransactionType.EXPENSE,
                    Paise(rs(1)),
                    ist(2026, 11, 15, 9, 30),
                    world.bank.meta.id,
                    title = "Probe",
                    lines = listOf(world.item(rs(1), world.travel)),
                ),
            )
        }

    private fun stored(id: TransactionId) = runBlocking { kit.transactions.get(id) }

    private fun actions(id: TransactionId) =
        runBlocking { kit.trailOf("ledger_transaction", id.value) }.map { it.action }

    /** A MANUAL budget "Goa trip" and [saved] assigned to it (an audited edit that changes only the budgets). */
    private fun assignToGoaTrip(saved: TransactionWithLines): Budget =
        runBlocking {
            val goa =
                kit.budgets.create(
                    BudgetDraft(
                        "Goa trip",
                        BudgetSchedule(PeriodType.MONTHLY, LocalDate.of(2026, 11, 1)),
                        Paise(rs(40_000)),
                        BudgetCounting.Manual,
                    ),
                )
            val txn = saved.transaction
            kit.transactions.edit(
                txn.meta.id,
                TransactionDraft(
                    txn.type,
                    txn.amount,
                    txn.occurredAt,
                    txn.accountId,
                    title = txn.title,
                    description = txn.description,
                    bankRef = txn.bankRef,
                    lines = saved.lines.map { LineDraft(it.meta.id, it.amount, it.categoryId, it.tagIds, it.note) },
                    budgetIds = setOf(goa.meta.id),
                ),
            )
            goa
        }

    // --- The detail

    @Test
    fun `a recent row opens the detail with its facts, its source and its bank reference, and no tab bar`() {
        seedLunch()
        showHost()

        tapRow(lunchRow)
        awaitText(loadedMarker)

        compose.tabCount() shouldBe 0
        listOf(
            "HDFC",
            "Groceries",
            "Gift, Trip",
            "Weekly shop",
            "UTR12345",
            "Verified",
        ).forEach { has(it) shouldBe true }
        hasDescription("Expense, ₹250.00") shouldBe true
        // The title is the header; nothing is drawn as an Items section for one item.
        has("Lunch") shouldBe true
        has("Items") shouldBe false
        has("Needs review") shouldBe false
    }

    @Test
    fun `the facts name the budgets an expense is in, and the history names the change to them`() {
        assignToGoaTrip(seedLunch())
        showHost()

        tapRow(lunchRow)
        awaitText(loadedMarker)

        has("Budgets") shouldBe true
        has("Goa trip") shouldBe true
        hasDescription("Budgets none → Goa trip", substring = true) shouldBe true
    }

    @Test
    fun `a deleted budget still reads by name on the detail, and an expense in no budget shows no Budgets fact`() {
        val goa = assignToGoaTrip(seedLunch())
        runBlocking { kit.budgets.delete(goa.meta.id) }
        writeProbe()
        showHost()

        tapRow(lunchRow)
        awaitText(loadedMarker)
        has("Goa trip") shouldBe true
        has("Budgets") shouldBe true
        compose.leaveDetail()
        awaitDescription(probeRow)

        tapRow(probeRow)
        awaitText(loadedMarker)
        has("Budgets") shouldBe false
    }

    @Test
    fun `an Items section appears only when there is more than one item`() {
        seedShopping()
        showHost()

        tapRow(shoppingRow)
        awaitText(loadedMarker)

        has("Items") shouldBe true
        has("Item 1 · Groceries") shouldBe true
        has("Item 2 · Dining") shouldBe true
        // An itemised transaction has no category fact of its own and cannot be split again from here.
        has("Split into items") shouldBe false
    }

    @Test
    fun `a single item transaction offers Split into items, which opens the editor on its items`() {
        seedLunch()
        showHost()
        tapRow(lunchRow)
        awaitText(loadedMarker)

        has("Split into items") shouldBe true
        tap("Split into items")
        awaitText("Item 1 amount")

        // The whole amount is still to be placed: the form opened with its items section, not as a plain edit.
        has("Edit entry") shouldBe true
        has("Remaining ₹250.00") shouldBe true
        has("Split into items") shouldBe false
    }

    @Test
    fun `Edit opens the form, and saving a new amount returns to the detail, whose history names the change`() {
        seedLunch()
        showHost()
        tapRow(lunchRow)
        awaitText(loadedMarker)

        tap("Edit")
        awaitText("Edit entry")
        compose.retypeAmount("250.00", "300")
        tap("Save")
        awaitDescription("Expense, ₹300.00")

        hasDescription("Amount ₹250.00 → ₹300.00", substring = true) shouldBe true
        hasDescription("Created", substring = true) shouldBe true
        compose.tabCount() shouldBe 0
        compose.onNodeWithContentDescription("Back").performClick()
        awaitDescription("Lunch, Groceries, HDFC, Gift, Trip, Expense, ₹300.00")
    }

    @Test
    fun `an unverified transaction says Needs review and offers Mark verified, which verifies it and records it`() {
        val saved = seedLunch()
        runBlocking {
            kit.writer.update(kit.transactionRepository, saved.transaction.meta.id) {
                it.copy(state = TxnState.UNVERIFIED, source = TxnSource.SMS)
            }
        }
        showHost()
        tapRow("Lunch, Groceries, HDFC, Gift, Trip, Expense, ₹250.00, Needs review")
        awaitText("Mark verified")

        has("Needs review") shouldBe true
        has("Added by Akash on Pixel · From a bank SMS") shouldBe true
        tap("Mark verified")
        awaitNoText("Mark verified")

        has("Needs review") shouldBe false
        has("Verified") shouldBe true
        hasDescription("Status Unverified → Verified", substring = true) shouldBe true
        stored(saved.transaction.meta.id)!!.transaction.state shouldBe TxnState.VERIFIED
    }

    @Test
    fun `a transfer shows both accounts and offers neither Split nor Mark verified`() {
        runBlocking { world.start() }
        val moved =
            runBlocking {
                kit.transfers.create(
                    TransferDraft(world.bank.meta.id, world.savings.meta.id, Paise(rs(1000)), ist(2026, 11, 15, 9)),
                )
            }
        showHost()

        tapRow("Transfer, HDFC → SBI, Transfer, ₹1,000.00")
        awaitText(loadedMarker)

        listOf("From account", "To account", "HDFC", "SBI").forEach { has(it) shouldBe true }
        has("Split into items") shouldBe false
        has("Mark verified") shouldBe false
        hasDescription("Transfer, ₹1,000.00") shouldBe true
        stored(moved.out.transaction.meta.id)!!.transaction.accountId shouldBe world.bank.meta.id
    }

    // --- Delete and Undo

    @Test
    fun `Delete returns to Home with Undo, and Undo restores the row with its items`() {
        val saved = seedShopping()
        showHost()
        tapRow(shoppingRow)
        awaitText(loadedMarker)

        tap("Delete")
        awaitText("Transaction deleted")
        // Home has read again: the row is gone, so the Undo is the only way back.
        awaitNoDescription(shoppingRow)
        has("Undo") shouldBe true
        stored(saved.transaction.meta.id) shouldBe null

        tap("Undo")
        awaitDescription(shoppingRow)

        val back = stored(saved.transaction.meta.id)!!
        back.lines.map { it.amount.value } shouldBe listOf(rs(300), rs(200))
        actions(saved.transaction.meta.id) shouldBe listOf(AuditAction.CREATE, AuditAction.DELETE, AuditAction.RESTORE)
        has("Transaction deleted") shouldBe false
    }

    @Test
    fun `letting the Undo time out keeps the transaction deleted and ends the offer`() {
        val saved = seedShopping()
        showHost()
        tapRow(shoppingRow)
        awaitText(loadedMarker)
        tap("Delete")
        awaitText("Transaction deleted")
        awaitNoDescription(shoppingRow)

        compose.mainClock.advanceTimeBy(11_000)
        awaitNoText("Undo")

        stored(saved.transaction.meta.id) shouldBe null
        actions(saved.transaction.meta.id) shouldBe listOf(AuditAction.CREATE, AuditAction.DELETE)
        // The offer is over for good: nothing is left on Home's entry to offer again.
        val home = checkNotNull(controller).getBackStackEntry(Routes.HOME)
        home.savedStateHandle.get<String?>(TRANSACTION_DELETED) shouldBe null
        hasDescription(shoppingRow) shouldBe false
    }

    @Test
    fun `an Undo not used is gone once Home is left, and does not come back with it`() {
        val saved = seedShopping()
        showHost()
        tapRow(shoppingRow)
        awaitText(loadedMarker)
        tap("Delete")
        awaitText("Transaction deleted")
        awaitNoDescription(shoppingRow)

        compose.tab("Transactions").performClick()
        awaitText("No transactions this month")
        writeProbe()
        compose.tab("Home").performClick()
        awaitDescription(probeRow)

        has("Transaction deleted") shouldBe false
        has("Undo") shouldBe false
        stored(saved.transaction.meta.id) shouldBe null
    }

    @Test
    fun `the Transactions tab offers the same Undo after a delete`() {
        val saved = seedShopping()
        showHost()
        compose.tab("Transactions").performClick()
        awaitDescription(shoppingRow)
        tapRow(shoppingRow)
        awaitText(loadedMarker)

        tap("Delete")
        awaitText("Transaction deleted")
        awaitNoDescription(shoppingRow)
        compose.tabCount() shouldBe 5

        tap("Undo")
        awaitDescription(shoppingRow)

        stored(saved.transaction.meta.id)!!.lines.size shouldBe 2
    }

    @Test
    fun `deleting a transfer and undoing it brings both legs back`() {
        runBlocking { world.start() }
        val moved =
            runBlocking {
                kit.transfers.create(
                    TransferDraft(world.bank.meta.id, world.savings.meta.id, Paise(rs(1000)), ist(2026, 11, 15, 9)),
                )
            }
        showHost()
        tapRow("Transfer, HDFC → SBI, Transfer, ₹1,000.00")
        awaitText(loadedMarker)

        tap("Delete")
        awaitText("Transaction deleted")
        awaitNoDescription("Transfer, HDFC → SBI, Transfer, ₹1,000.00")
        stored(moved.out.transaction.meta.id) shouldBe null
        stored(moved.into.transaction.meta.id) shouldBe null

        tap("Undo")
        awaitDescription("Transfer, HDFC → SBI, Transfer, ₹1,000.00")

        stored(moved.out.transaction.meta.id)!!.transaction.accountId shouldBe world.bank.meta.id
        stored(moved.into.transaction.meta.id)!!.transaction.accountId shouldBe world.savings.meta.id
    }

    @Test
    fun `an Undo that core refuses says why and leaves the transaction deleted`() {
        val saved = seedShopping()
        showHost()
        tapRow(shoppingRow)
        awaitText(loadedMarker)
        tap("Delete")
        awaitText("Transaction deleted")
        awaitNoDescription(shoppingRow)
        runBlocking { kit.categories.delete(world.dining.meta.id) }

        tap("Undo")
        awaitText("Can't undo: an account, category or tag it uses was deleted.")

        stored(saved.transaction.meta.id) shouldBe null
        hasDescription(shoppingRow) shouldBe false
    }

    // --- Ids that are not a transaction

    @Test
    fun `an unknown id returns to Home with a message`() {
        runBlocking { world.start() }
        showHost()
        writeProbe()

        compose.runOnUiThread { checkNotNull(controller).navigate(Routes.transactionDetail("no-such-id")) }
        awaitText("That transaction no longer exists")
        awaitDescription(probeRow)

        compose.tabCount() shouldBe 5
        has("Delete") shouldBe false
    }
}
