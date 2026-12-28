package dev.imagh.pft.app.ui.nav

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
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
import dev.imagh.pft.ledger.category.CategoryColour
import dev.imagh.pft.ledger.category.CategoryDraft
import dev.imagh.pft.ledger.category.CategoryKind
import dev.imagh.pft.ledger.transaction.LineDraft
import dev.imagh.pft.ledger.transaction.TransactionDraft
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.TransactionWithLines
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

/**
 * Splitting a transaction into items end to end (slice C C4c, IT C4b): real in-memory Room through [PftNavHost]
 * with a fixed clock. A saved Rs 2,000 expense is split into three items while the Remaining line counts down to
 * zero and Save waits for it; the items reopen as stored; removing one leaves Rs 500 to place, and "Fill remaining"
 * places it; removing down to one item returns the plain form; the add form splits too; the route's `split` flag
 * opens the section. The window is tall because each item is a card of its own.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h4000dp-xxhdpi")
class TransactionItemsFlowTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val database: PftDatabase = TestDatabase.create()
    private val kit = RoomTestKit(database)
    private val world = QueryWorld(kit)
    private val now = Clock.fixed(ist(2026, 11, 15, 10), RoomTestKit.ZONE)
    private var controller: NavHostController? = null
    private lateinit var stationery: Category
    private lateinit var utilities: Category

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
        compose.tab("Transactions").performClick()
    }

    private fun awaitText(text: String) =
        awaitMain {
            compose.waitForIdle()
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }

    private fun awaitDescription(
        text: String,
        substring: Boolean = false,
    ) = awaitMain {
        compose.waitForIdle()
        compose.onAllNodesWithContentDescription(text, substring).fetchSemanticsNodes().isNotEmpty()
    }

    private fun type(
        label: String,
        text: String,
    ) = compose.onNodeWithText(label).performTextInput(text)

    private fun tap(text: String) = compose.onNodeWithText(text).performClick()

    /** Opens a picker field of the form (by its spoken label) and taps [choice] in its sheet. */
    private fun choose(
        field: String,
        choice: String,
    ) {
        compose.onNodeWithContentDescription(field, substring = true).performClick()
        awaitText(choice)
        compose.onNodeWithText(choice).performClick()
        compose.waitForIdle()
    }

    /** Waits for the Remaining line to read [text]: one node, so the figure is what the state says. */
    private fun remaining(text: String) = awaitText(text)

    private suspend fun expense(
        name: String,
        colour: CategoryColour,
    ) = kit.categories.create(null, CategoryKind.EXPENSE, CategoryDraft(name, colour))

    private fun categories() =
        runBlocking {
            world.start()
            stationery = expense("Stationery", CategoryColour.SLATE)
            utilities = expense("Utilities", CategoryColour.OLIVE)
        }

    private fun seedPlain(): TransactionWithLines =
        runBlocking {
            kit.transactions.create(
                TransactionDraft(
                    TransactionType.EXPENSE,
                    Paise(200_000),
                    ist(2026, 11, 15, 9),
                    world.bank.meta.id,
                    title = "Shopping",
                    lines = listOf(LineDraft(null, Paise(200_000), world.groceries.meta.id)),
                ),
            )
        }

    private fun seedItemised(): TransactionWithLines =
        runBlocking {
            kit.transactions.create(
                TransactionDraft(
                    TransactionType.EXPENSE,
                    Paise(200_000),
                    ist(2026, 11, 15, 9),
                    world.bank.meta.id,
                    title = "Shopping",
                    lines =
                        listOf(
                            LineDraft(null, Paise(120_000), world.groceries.meta.id),
                            LineDraft(null, Paise(30_000), stationery.meta.id),
                            LineDraft(null, Paise(50_000), utilities.meta.id),
                        ),
                ),
            )
        }

    private fun stored(saved: TransactionWithLines) =
        checkNotNull(runBlocking { kit.transactions.get(saved.transaction.meta.id) })

    private fun openFromTab(row: String) {
        awaitDescription(row)
        compose.onAllNodesWithContentDescription(row).onFirst().performClick()
        compose.editFromDetail()
    }

    @Test
    fun `a saved expense is split into three items and the remaining figure counts down to zero`() {
        categories()
        val saved = seedPlain()
        showHost()
        openFromTab("Shopping, Groceries, HDFC, Expense, ₹2,000.00")

        tap("Split into items")
        awaitText("Item 1 amount")
        remaining("Remaining ₹2,000.00")
        compose.onNodeWithText("Save").assertIsNotEnabled()

        type("Item 1 amount", "1200")
        remaining("Remaining ₹800.00")
        compose.onNodeWithText("Save").assertIsNotEnabled()

        type("Item 2 amount", "300")
        choose("Item 2 category", "Stationery")
        remaining("Remaining ₹500.00")
        compose.onNodeWithText("Save").assertIsNotEnabled()

        tap("Add item")
        awaitText("Item 3 amount")
        type("Item 3 amount", "500")
        choose("Item 3 category", "Utilities")
        remaining("Remaining ₹0.00")
        compose.onNodeWithText("Save").assertIsEnabled().performClick()
        compose.leaveDetail()
        awaitDescription("3 items", substring = true)

        val after = stored(saved)
        after.lines.map { it.amount } shouldBe listOf(Paise(120_000), Paise(30_000), Paise(50_000))
        after.lines.map { it.categoryId } shouldBe
            listOf(world.groceries.meta.id, stationery.meta.id, utilities.meta.id)
        after.lines[0].meta.id shouldBe
            saved.lines
                .single()
                .meta.id
        database.rowCount("ledger_transaction") shouldBe 1
    }

    @Test
    fun `the items reopen as stored, removing one leaves 500 to place and Fill remaining places it`() {
        categories()
        val saved = seedItemised()
        showHost()
        openFromTab("Shopping, 3 items, HDFC, Expense, ₹2,000.00")

        awaitText("Item 3 amount")
        compose.onNode(hasSetTextAction() and hasText("1,200.00")).assertExists()
        compose.onNode(hasSetTextAction() and hasText("300.00")).assertExists()
        compose.onNode(hasSetTextAction() and hasText("500.00")).assertExists()
        remaining("Remaining ₹0.00")

        compose.onNodeWithContentDescription("Remove item 3").performClick()
        remaining("Remaining ₹500.00")
        compose.onNodeWithText("Save").assertIsNotEnabled()

        compose.onAllNodesWithText("Fill remaining")[1].performClick()
        remaining("Remaining ₹0.00")
        compose.onNodeWithText("Save").assertIsEnabled().performClick()
        compose.leaveDetail()
        awaitDescription("2 items", substring = true)

        val after = stored(saved)
        after.lines.map { it.amount } shouldBe listOf(Paise(120_000), Paise(80_000))
        after.lines.map { it.meta.id } shouldBe saved.lines.take(2).map { it.meta.id }
    }

    @Test
    fun `an item's category sheet shows that item's category as the chosen one`() {
        categories()
        seedItemised()
        showHost()
        openFromTab("Shopping, 3 items, HDFC, Expense, ₹2,000.00")
        awaitText("Item 3 amount")

        compose.onNodeWithContentDescription("Item 3 category", substring = true).performClick()
        awaitText("Utilities")

        compose.onNode(isSelected() and hasText("Utilities")).assertExists()
        compose.onAllNodesWithText("Groceries").fetchSemanticsNodes().size shouldBe 1
        compose.onNode(isSelected() and hasText("Groceries")).assertDoesNotExist()
    }

    @Test
    fun `removing down to one item returns the plain form with that item's category`() {
        categories()
        val saved = seedItemised()
        showHost()
        openFromTab("Shopping, 3 items, HDFC, Expense, ₹2,000.00")
        awaitText("Item 3 amount")

        compose.onNodeWithContentDescription("Remove item 3").performClick()
        compose.onNodeWithContentDescription("Remove item 2").performClick()
        awaitText("Split into items")

        compose.onAllNodesWithText("Add item").fetchSemanticsNodes().size shouldBe 0
        compose.onAllNodesWithContentDescription("Category (optional), Groceries").fetchSemanticsNodes().size shouldBe 1
        compose.onNodeWithText("Save").assertIsEnabled().performClick()
        compose.leaveDetail()
        awaitDescription("Shopping, Groceries, HDFC, Expense, ₹2,000.00")

        val line = stored(saved).lines.single()
        line.amount shouldBe Paise(200_000)
        line.categoryId shouldBe world.groceries.meta.id
    }

    @Test
    fun `the add form splits a new transaction into items and saves it`() {
        categories()
        showHost()
        awaitText("No transactions this month")
        compose.onNodeWithContentDescription("Add transaction").performClick()
        compose.awaitAmountField()

        compose.typeAmount("2000")
        choose("Account", "HDFC")
        tap("Split into items")
        awaitText("Item 1 amount")
        remaining("Remaining ₹2,000.00")
        type("Item 1 amount", "1200")
        choose("Item 1 category", "Groceries")
        type("Item 2 amount", "800")
        choose("Item 2 category", "Utilities")
        compose.onNodeWithContentDescription("Item 2 tags", substring = true).performClick()
        awaitText("Trip")
        tap("Trip")
        tap("Done")
        compose.waitForIdle()
        remaining("Remaining ₹0.00")
        compose.onNodeWithText("Save").assertIsEnabled().performClick()
        awaitDescription("2 items", substring = true)

        val stored = checkNotNull(runBlocking { kit.transactions.get(allIds().single()) })
        stored.transaction.amount shouldBe Paise(200_000)
        stored.lines.map { it.amount } shouldBe listOf(Paise(120_000), Paise(80_000))
        stored.lines.map { it.categoryId } shouldBe listOf(world.groceries.meta.id, utilities.meta.id)
        stored.lines.map { it.tagIds } shouldBe listOf(emptySet(), setOf(world.trip.meta.id))
    }

    @Test
    fun `an over-allocation reads Over by, never a negative figure, and Save waits`() {
        categories()
        seedPlain()
        showHost()
        openFromTab("Shopping, Groceries, HDFC, Expense, ₹2,000.00")
        tap("Split into items")
        awaitText("Item 1 amount")

        type("Item 1 amount", "2500")

        remaining("Over by ₹500.00")
        compose.onAllNodesWithText("Remaining", substring = true).fetchSemanticsNodes().size shouldBe 0
        compose.onNodeWithText("Save").assertIsNotEnabled()
    }

    @Test
    fun `the route's split flag opens a stored plain transaction with its items section`() {
        categories()
        val saved = seedPlain()
        showHost()
        awaitDescription("Shopping, Groceries, HDFC, Expense, ₹2,000.00")

        compose.runOnUiThread {
            val id = saved.transaction.meta.id.value
            checkNotNull(controller).navigate(Routes.transactionEdit(id = id, split = true))
        }

        awaitText("Item 2 amount")
        remaining("Remaining ₹2,000.00")
        compose.onAllNodesWithText("Split into items").fetchSemanticsNodes().size shouldBe 0
    }

    private fun allIds() =
        database.openHelper.readableDatabase.query("SELECT id FROM ledger_transaction").use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(
                        dev.imagh.pft.ledger.ids
                            .TransactionId(cursor.getString(0)),
                    )
                }
            }
        }
}
