package dev.imagh.pft.app.ui.nav

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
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
import dev.imagh.pft.ledger.loan.Loan
import dev.imagh.pft.ledger.loan.LoanDraft
import dev.imagh.pft.money.Paise
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.flow.MutableStateFlow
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
 * The Loans screen end to end (slice F6a, plan FD13): real in-memory Room, the real navigation host and the real
 * loan services, with loans and their linked EMIs seeded through the services. It asserts what is on screen, never
 * that anything was called. "Today" is 8 Dec 2026 in Kolkata. Amounts read in the test locale (en-US, Indian
 * grouping from `PaiseFormat`, always two decimals).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h1400dp-xxhdpi")
class LoansFlowTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val database: PftDatabase = TestDatabase.create()
    private val kit = RoomTestKit(database)
    private val world = QueryWorld(kit)
    private val today = LocalDate.of(2026, 12, 8)
    private val now = Clock.fixed(Instant.parse("2026-12-08T04:30:00Z"), RoomTestKit.ZONE)

    @After
    fun closeDatabase() = database.closeWhenIdle()

    private fun <T> blocking(block: suspend () -> T): T = runBlocking { block() }

    private fun loan(
        name: String,
        rupees: Long = 25_000,
        tenure: Int? = 240,
        before: Int = 0,
        emis: Int = 0,
    ): Loan =
        blocking {
            val created =
                kit.loans.create(
                    LoanDraft(
                        lender = "HDFC Bank",
                        name = name,
                        emiAmount = Paise(rupees * 100),
                        firstEmiDate = LocalDate.of(2026, 1, 5),
                        tenureMonths = tenure,
                        emisBeforeTracking = before,
                    ),
                )
            repeat(emis) { index ->
                val saved = world.spend(ist(2026, 11, index + 1), world.item(rupees * 100))
                kit.loanLinks.linkEmi(saved.transaction.meta.id, created.meta.id)
            }
            created
        }

    /** The household's usual loans: three open (one all paid, one with no tenure) and one closed. */
    private fun seedLoans() {
        blocking { world.start() }
        loan("Home loan", before = 36, emis = 2)
        loan("Car loan", rupees = 9_500, tenure = null, emis = 2)
        loan("iPhone EMI", rupees = 4_500, tenure = 12, before = 11, emis = 1)
        val laptop = loan("Laptop", rupees = 3_000, tenure = 12, before = 4)
        blocking { kit.loanSchedules.close(laptop.meta.id, today) }
    }

    private fun show() {
        compose.setContent {
            val navController = rememberNavController()
            PftTheme(ThemePrefs(dynamicColor = false)) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1f)) {
                    PftNavHost(
                        AppServices(database, EpochMillis.clock(), kit.auditLog),
                        hasIdentity = true,
                        lock = testAppLock(),
                        navController = navController,
                        clock = { now },
                        catchUpRuns = MutableStateFlow(0),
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

    private fun awaitText(text: String) =
        awaitMain {
            compose.waitForIdle()
            has(text)
        }

    /** More, then its "Loans" row; waits for the screen to have read (its subtitle says how many are open). */
    private fun openLoans(subtitle: String) {
        compose.openMore()
        compose.onNodeWithText("Loans").performClick()
        awaitText(subtitle)
    }

    private fun top(text: String) =
        compose
            .onNodeWithText(text)
            .fetchSemanticsNode()
            .boundsInRoot.top

    /** How many nodes of the merged tree say [words], in their text or their description. */
    private fun nodesSaying(words: String): Int =
        compose
            .onAllNodes(SemanticsMatcher("says $words") { it.says(words) })
            .fetchSemanticsNodes()
            .size

    private fun SemanticsNode.says(words: String): Boolean =
        config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text.contains(words) } ||
            config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it.contains(words) }

    // --- getting there

    @Test
    fun `More lists Loans under Recurring with its words, and tapping it opens the screen`() {
        seedLoans()
        show()
        compose.openMore()

        compose.onNodeWithText("EMIs and what is left to pay").assertIsDisplayed()
        (top("Loans") > top("Recurring")) shouldBe true
        compose.onNodeWithText("Loans").performClick()

        awaitText("3 open")
        // A pushed screen: the tab bar is hidden and Back returns to More.
        compose.tabCount() shouldBe 0
        compose.onNodeWithContentDescription("Back").performClick()
        awaitText("Categories")
        compose.tabCount() shouldBe TAB_ORDER.size
    }

    // --- what the rows say

    @Test
    fun `an open loan reads its name, EMI and paid count, its meter and what is left, each once`() {
        seedLoans()
        show()
        openLoans("3 open")

        compose.onNodeWithText("Home loan").assertIsDisplayed()
        // 36 paid before tracking and 2 linked EMIs make 38 of 240; 202 left at 25,000.
        compose.onNodeWithText("₹25,000.00 a month · 38 of 240 paid").assertIsDisplayed()
        compose.onNodeWithContentDescription("left to pay, ₹50,50,000.00").assertIsDisplayed()
        compose.onNodeWithContentDescription("Progress 15%").assertIsDisplayed()
        nodesSaying("Home loan") shouldBe 1
        nodesSaying("₹50,50,000.00") shouldBe 1
        nodesSaying("38 of 240 paid") shouldBe 1
    }

    @Test
    fun `a loan with no tenure reads only how many EMIs are paid, with no meter and nothing left`() {
        seedLoans()
        show()
        openLoans("3 open")

        compose.onNodeWithText("₹9,500.00 a month · 2 paid").assertIsDisplayed()
        // The meter and the figure belong to the loans with a tenure: Home loan's only.
        compose.onAllNodesWithContentDescription("Progress", substring = true).fetchSemanticsNodes().size shouldBe 2
        compose.onAllNodesWithContentDescription("left to pay", substring = true).fetchSemanticsNodes().size shouldBe 1
    }

    @Test
    fun `a loan whose EMIs are all paid says All paid, still open and with nothing left to pay`() {
        seedLoans()
        show()
        openLoans("3 open")

        compose.onNodeWithText("All paid").assertIsDisplayed()
        compose.onNodeWithText("₹4,500.00 a month · 12 of 12 paid").assertIsDisplayed()
        compose.onNodeWithContentDescription("Progress 100%").assertIsDisplayed()
    }

    @Test
    fun `open loans are listed by name ignoring case, above the collapsed Closed section`() {
        seedLoans()
        show()
        openLoans("3 open")

        val order = listOf("Car loan", "Home loan", "iPhone EMI", "Closed (1)")
        order.map(::top) shouldBe order.map(::top).sorted()
        has("Laptop") shouldBe false
    }

    @Test
    fun `the closed loan is in its collapsed section and shows Closed once it is opened`() {
        seedLoans()
        show()
        openLoans("3 open")

        compose.onNodeWithText("Closed (1)").performClick()
        awaitText("Laptop")

        compose.onNodeWithText("Closed").assertIsDisplayed()
        compose.onNodeWithText("₹3,000.00 a month · 4 of 12 paid").assertIsDisplayed()
        // Closed means nothing is left to pay: still only Home loan's figure.
        compose.onAllNodesWithContentDescription("left to pay", substring = true).fetchSemanticsNodes().size shouldBe 1
    }

    // --- nothing yet

    @Test
    fun `with no loans it says so and explains what to add`() {
        blocking { world.start() }
        show()
        openLoans("None yet")

        compose.onNodeWithText("No loans yet").assertIsDisplayed()
        compose
            .onNodeWithText(
                "Add a home, car or phone EMI to see what is left to pay and to log each EMI as it falls due.",
            ).assertIsDisplayed()
    }

    @Test
    fun `the add button is there and a row is tappable and opens that loan's detail`() {
        seedLoans()
        show()
        openLoans("3 open")

        compose.onNodeWithContentDescription("Add loan").assertIsDisplayed()
        // The row says the loan once and can be clicked (itself or an ancestor).
        compose
            .onAllNodes(hasText("Home loan") and (hasClickAction() or hasAnyAncestor(hasClickAction())))
            .fetchSemanticsNodes()
            .size shouldBe 1

        compose.onNodeWithText("Home loan").performClick()

        awaitText("HDFC Bank")
        awaitText("Includes 36 EMIs paid before tracking")
        compose.tabCount() shouldBe 0
    }
}
