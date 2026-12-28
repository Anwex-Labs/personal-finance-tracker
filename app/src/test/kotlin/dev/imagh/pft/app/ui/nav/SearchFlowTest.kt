package dev.imagh.pft.app.ui.nav

import android.os.Looper
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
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
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.ledger.loan.LoanDraft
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Clock
import java.time.Duration
import java.time.LocalDate

/**
 * Search end to end (slice C C5b): real in-memory Room and real FTS through [PftNavHost] with a fixed clock. The
 * Transactions tab's Search action opens the screen (no tab bar); "notebook" finds an itemised transaction's note and
 * a description in other months, as day groups of rows; a result opens its detail, Back returns to the search with
 * its text and results, and Back again to the tab; a delete from the detail returns with Undo; hostile text neither
 * crashes nor matches everything. The wait after typing is driven on Robolectric's virtual clock, never slept.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h2000dp-xxhdpi")
class SearchFlowTest {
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

    private fun hasDescription(text: String) =
        compose.onAllNodesWithContentDescription(text).fetchSemanticsNodes().isNotEmpty()

    private fun awaitText(text: String) =
        awaitMain {
            compose.waitForIdle()
            has(text)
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

    /** Opens the Transactions tab and then Search from its header. */
    private fun openSearch() {
        compose.tab("Transactions").performClick()
        awaitDescription("Search")
        compose.onNodeWithContentDescription("Search").performClick()
        awaitText("Search transactions")
    }

    /** Types [text] and lets the 300 ms wait pass on the virtual clock, so the search runs. */
    private fun type(text: String) {
        compose.onNode(hasSetTextAction()).performTextReplacement(text)
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(SEARCH_WAIT_MILLIS))
        compose.waitForIdle()
    }

    private val shoppingRow = "Shopping, 2 items, HDFC, Expense, ₹500.00"
    private val stationeryRow = "Stationery, Groceries, HDFC, Expense, ₹40.00"
    private val lunchRow = "Lunch, Groceries, HDFC, Expense, ₹250.00"

    /** An itemised November row with a "Notebook" item note, an October one with that description, and a lunch. */
    private fun seed(): TransactionId =
        runBlocking {
            world.start()
            val shopping =
                kit.transactions.create(
                    TransactionDraft(
                        TransactionType.EXPENSE,
                        Paise(rs(500)),
                        ist(2026, 11, 15, 9),
                        world.bank.meta.id,
                        title = "Shopping",
                        lines =
                            listOf(
                                world.item(rs(300), world.groceries).copy(note = "Notebook"),
                                world.item(rs(200), world.dining),
                            ),
                    ),
                )
            kit.transactions.create(
                TransactionDraft(
                    TransactionType.EXPENSE,
                    Paise(rs(40)),
                    ist(2026, 10, 3, 9),
                    world.bank.meta.id,
                    title = "Stationery",
                    description = "Notebook for school",
                    lines = listOf(world.item(rs(40), world.groceries)),
                ),
            )
            kit.transactions.create(
                TransactionDraft(
                    TransactionType.EXPENSE,
                    Paise(rs(250)),
                    ist(2026, 11, 14, 9),
                    world.bank.meta.id,
                    title = "Lunch",
                    lines = listOf(world.item(rs(250), world.groceries)),
                ),
            )
            shopping.transaction.meta.id
        }

    // --- Opening search

    @Test
    fun `the Transactions tab's Search action opens search with no tab bar and no rows yet`() {
        seed()
        showHost()
        compose.tab("Transactions").performClick()
        awaitDescription(lunchRow)
        compose.tabCount() shouldBe 5

        compose.onNodeWithContentDescription("Search").performClick()
        awaitText("Search transactions")

        compose.tabCount() shouldBe 0
        // The keyboard is ready: the field has focus when the search opens.
        compose.onNode(hasSetTextAction()).assertIsFocused()
        // An empty query shows nothing: no row, no day heading, no message, though three transactions exist.
        hasDescription(lunchRow) shouldBe false
        hasDescription(shoppingRow) shouldBe false
        has("No matches") shouldBe false
    }

    @Test
    fun `Home has no Search action, only the Transactions tab does`() {
        seed()
        showHost()

        hasDescription("Search") shouldBe false
    }

    // --- Finding

    @Test
    fun `notebook finds the itemised note and the description across months, as day groups of rows`() {
        seed()
        showHost()
        openSearch()

        type("notebook")
        awaitDescription(shoppingRow)

        hasDescription(stationeryRow) shouldBe true
        // The lunch does not match, and a day group is headed by its day: the 15th is Today, 3 October is a date.
        hasDescription(lunchRow) shouldBe false
        has("Today") shouldBe true
        has("No matches") shouldBe false
        has("Showing the first 500") shouldBe false
    }

    @Test
    fun `a converted purchase is still found, with the Converted to EMI chip once and its amount`() {
        val shopping = seed()
        runBlocking {
            val loan =
                kit.loans.create(
                    LoanDraft(
                        "HDFC Bank",
                        "Shopping EMI",
                        emiAmount = Paise(rs(2_500)),
                        firstEmiDate = LocalDate.of(2026, 12, 5),
                    ),
                )
            kit.loanLinks.markConverted(shopping, loan.meta.id)
        }
        showHost()
        openSearch()

        type("notebook")
        awaitDescription("$shoppingRow, Converted to EMI")

        // The stationery row, not converted, is unchanged; the chip is drawn once, beside the one converted row.
        hasDescription(stationeryRow) shouldBe true
        compose.onAllNodesWithText("Converted to EMI", useUnmergedTree = true).fetchSemanticsNodes().size shouldBe 1
    }

    @Test
    fun `text that matches nothing says so`() {
        seed()
        showHost()
        openSearch()

        type("zomato")
        awaitText("No matches")

        hasDescription(shoppingRow) shouldBe false
    }

    @Test
    fun `hostile text neither crashes nor lists every transaction`() {
        seed()
        showHost()
        openSearch()

        type("\" OR * NEAR(a b) -c' ; DROP TABLE ledger_transaction; --")
        awaitText("No matches")

        hasDescription(lunchRow) shouldBe false
        hasDescription(shoppingRow) shouldBe false
        database.rowCount("ledger_transaction") shouldBe 3L
    }

    // --- Detail and back

    @Test
    fun `a result opens its detail, Back returns to the search with its text and results, and Back again to the tab`() {
        seed()
        showHost()
        openSearch()
        type("notebook")
        awaitDescription(shoppingRow)

        tapRow(shoppingRow)
        awaitText(DETAIL_MARKER)
        compose.tabCount() shouldBe 0
        compose.onNodeWithContentDescription("Back").performClick()
        awaitText("Search transactions")

        // Back on the search: its text and rows are as they were left, and still no tab bar.
        awaitDescription(shoppingRow)
        has("notebook") shouldBe true
        compose.tabCount() shouldBe 0
        // Coming back does not pop the keyboard up again.
        compose.onNode(hasSetTextAction()).assertIsNotFocused()

        compose.onNodeWithContentDescription("Back").performClick()
        awaitDescription(lunchRow)
        compose.tabCount() shouldBe 5
        has("Search transactions") shouldBe false
    }

    @Test
    fun `Delete from a result returns to the search with Undo, and Undo puts the row back in the results`() {
        val shopping = seed()
        showHost()
        openSearch()
        type("notebook")
        awaitDescription(shoppingRow)
        tapRow(shoppingRow)
        awaitText(DETAIL_MARKER)

        tap("Delete")
        awaitText("Transaction deleted")
        awaitNoDescription(shoppingRow)
        runBlocking { kit.transactions.get(shopping) } shouldBe null

        tap("Undo")
        awaitDescription(shoppingRow)

        runBlocking { kit.transactions.get(shopping) }!!.lines.size shouldBe 2
        has("Transaction deleted") shouldBe false
    }

    @Test
    fun `an unknown id opened from search comes back with a message`() {
        seed()
        showHost()
        openSearch()
        type("notebook")
        awaitDescription(shoppingRow)

        compose.runOnUiThread { checkNotNull(controller).navigate(Routes.transactionDetail("no-such-id")) }
        awaitText("That transaction no longer exists")

        awaitDescription(shoppingRow)
        compose.tabCount() shouldBe 0
    }

    private companion object {
        /** The search's wait after the last keystroke, with a millisecond to spare. */
        const val SEARCH_WAIT_MILLIS = 301L
    }
}
