package dev.imagh.pft.app.ui.nav

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.espresso.Espresso
import dev.imagh.pft.app.data.PftDatabase
import dev.imagh.pft.app.data.QueryWorld
import dev.imagh.pft.app.data.QueryWorld.Companion.ist
import dev.imagh.pft.app.data.QueryWorld.Companion.rs
import dev.imagh.pft.app.data.audit.RoomAuditLog
import dev.imagh.pft.app.data.common.EpochMillis
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.log.SafeLog
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.app.testing.awaitSettled
import dev.imagh.pft.app.testing.closeWhenIdle
import dev.imagh.pft.app.testing.testAppLock
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.ledger.loan.Loan
import dev.imagh.pft.ledger.loan.LoanDraft
import dev.imagh.pft.ledger.transaction.TransactionDraft
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.TransferDraft
import dev.imagh.pft.money.Paise
import io.kotest.matchers.collections.shouldBeEmpty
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
import org.robolectric.shadows.ShadowLog
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * The loan actions of the transaction detail end to end (slice F7a, plan FD5, FD13): real in-memory Room, the real
 * navigation host and the real loan services. An expense is linked to a loan as an EMI, converted into one, converted
 * into a new loan from its own purchase and unlinked, and what the detail, the loan, Home's spend, the history and the
 * stored rows say is read after each. "Now" is 15 Nov 2026 10:00 in Kolkata; the two expenses are that morning's.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h2400dp-xxhdpi")
class TransactionLoanFlowTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val database: PftDatabase = TestDatabase.create()
    private val kit = RoomTestKit(database)
    private val world = QueryWorld(kit)
    private val zone = RoomTestKit.ZONE
    private val now: Clock = Clock.fixed(ist(2026, 11, 15, 10), zone)
    private var navController: NavHostController? = null
    private var lunch: TransactionId? = null

    /** The clock the UI writes on: [now], moving on a millisecond at each reading so audit rows keep their order. */
    private val uiClock: Clock =
        object : Clock() {
            private var readings = 0L

            override fun getZone() = now.zone

            override fun withZone(zone: ZoneId?): Clock = this

            override fun instant(): Instant = now.instant().plusMillis(readings++)
        }

    @After
    fun closeDatabase() = database.closeWhenIdle()

    private fun <T> blocking(block: suspend () -> T): T = runBlocking { block() }

    /** The household, the seeded categories (a loan's schedule needs "Loan EMI"), Lunch of Rs 250 and Bus of Rs 100. */
    private fun seed() =
        blocking {
            world.start()
            kit.categories.seedDefaults()
            lunch = spend("Lunch", 250)
            spend("Bus", 100)
        }

    private fun spend(
        title: String,
        rupees: Long,
    ): TransactionId =
        blocking {
            kit.transactions
                .create(
                    TransactionDraft(
                        TransactionType.EXPENSE,
                        Paise(rs(rupees)),
                        ist(2026, 11, 15, 9),
                        world.bank.meta.id,
                        title = title,
                        lines = listOf(world.item(rs(rupees), world.groceries)),
                    ),
                ).transaction.meta.id
        }

    private fun loan(name: String): Loan =
        blocking {
            kit.loans.create(
                LoanDraft("HDFC Bank", name, emiAmount = Paise(rs(2_500)), firstEmiDate = LocalDate.of(2026, 12, 5)),
            )
        }

    private fun show() {
        compose.setContent {
            val controller = rememberNavController()
            navController = controller
            PftTheme(ThemePrefs(dynamicColor = false)) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1f)) {
                    PftNavHost(
                        AppServices(database, EpochMillis.clock(uiClock), RoomAuditLog(database.auditDao())),
                        hasIdentity = true,
                        lock = testAppLock(),
                        navController = controller,
                        clock = { now },
                        catchUpRuns = MutableStateFlow(0),
                    )
                }
            }
        }
        compose.awaitHomeLoaded()
    }

    private fun has(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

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

    private fun awaitDescription(text: String) =
        awaitMain {
            compose.waitForIdle()
            compose.onAllNodesWithContentDescription(text).fetchSemanticsNodes().isNotEmpty()
        }

    private fun tap(text: String) = compose.onNodeWithText(text).performClick()

    private fun route() = navController!!.currentDestination?.route

    private fun awaitRoute(route: String) =
        awaitMain {
            compose.waitForIdle()
            route() == route
        }

    /** The one row of the merged tree that says [words] (a transaction row is one node with one description). */
    private fun row(words: String) = compose.onNode(SemanticsMatcher("says $words") { it.says(words) })

    /** How many nodes of the merged tree say [words], in their text or their description. */
    private fun nodesSaying(words: String): Int =
        compose
            .onAllNodes(SemanticsMatcher("says $words") { it.says(words) })
            .fetchSemanticsNodes()
            .size

    private fun SemanticsNode.says(words: String): Boolean =
        config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text.contains(words) } ||
            config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it.contains(words) }

    private fun openMenu() {
        compose.onNodeWithContentDescription("More options").performClick()
        compose.waitForIdle()
    }

    /** From Home: opens the detail of the expense called [title] and waits for it to have read. */
    private fun openDetail(title: String) {
        row(title).performClick()
        awaitRoute(Routes.TRANSACTION_DETAIL)
        awaitText(DETAIL_MARKER)
    }

    /** Opens the detail of [id] directly (an income or a transfer has no row on Home to tap) and waits for it. */
    private fun openDetailOf(id: String) {
        compose.runOnUiThread { navController!!.navigate(Routes.transactionDetail(id)) }
        awaitRoute(Routes.TRANSACTION_DETAIL)
        awaitText(DETAIL_MARKER)
    }

    private fun stored(id: TransactionId) = checkNotNull(blocking { kit.transactionRepository.get(id) })

    private fun trail(id: TransactionId) = blocking { kit.trailOf("ledger_transaction", id.value) }.map { it.action }

    private fun logLines() = ShadowLog.getLogs().filter { it.tag == SafeLog.TAG }.map { it.msg }

    // --- what the overflow offers

    @Test
    fun `an expense's overflow offers Link to a loan and Converted to EMI, and a linked one only Unlink from loan`() {
        seed()
        val home = loan("Home loan")
        show()
        openDetail("Lunch")

        openMenu()
        has("Link to a loan") shouldBe true
        has("Converted to EMI") shouldBe true
        has("Unlink from loan") shouldBe false

        // Once linked, the overflow follows the stored link.
        tap("Link to a loan")
        awaitText("Which loan is this an EMI of?")
        tap("Home loan")
        awaitText("EMI · Home loan")
        openMenu()
        has("Unlink from loan") shouldBe true
        has("Link to a loan") shouldBe false
        has("Converted to EMI") shouldBe false
        stored(lunchId()).loanId shouldBe home.meta.id
    }

    @Test
    fun `an income and a transfer offer no loan action and no Loan fact`() {
        seed()
        loan("Home loan")
        val income =
            blocking {
                world
                    .earn(rs(1_000), ist(2026, 11, 14, 9))
                    .transaction.meta.id.value
            }
        val moved =
            blocking {
                kit.transfers.create(
                    TransferDraft(
                        world.bank.meta.id,
                        world.savings.meta.id,
                        Paise(rs(100)),
                        ist(2026, 11, 14, 9),
                        "Move",
                    ),
                )
            }
        show()

        listOf(income, moved.out.transaction.meta.id.value).forEach { id ->
            openDetailOf(id)

            openMenu()
            has("Add to goal") shouldBe true // the menu is open, for the goal alone (slice G6b)
            has("Link to a loan") shouldBe false
            has("Converted to EMI") shouldBe false
            has("Loan") shouldBe false
            Espresso.pressBack()
            compose.waitForIdle()
            compose.onNodeWithContentDescription("Back").performClick()
            awaitRoute(Routes.HOME)
        }
    }

    // --- link, the fact, the loan's EMIs, unlink

    @Test
    fun `linking shows EMI and the loan's name, the loan lists it, the history says so, and Unlink removes both`() {
        seed()
        val home = loan("Home loan")
        show()
        openDetail("Lunch")
        has("Loan") shouldBe false

        openMenu()
        tap("Link to a loan")
        awaitText("Which loan is this an EMI of?")
        tap("Home loan")
        awaitText("EMI · Home loan")

        compose.onNode(hasText("Loan") and hasText("EMI · Home loan")).assertExists()
        nodesSaying("Linked to loan Home loan") shouldBe 1
        stored(lunchId()).loanId shouldBe home.meta.id
        trail(lunchId()) shouldBe listOf(AuditAction.CREATE, AuditAction.UPDATE)

        // The fact opens the loan, whose EMIs now list this expense.
        tap("EMI · Home loan")
        awaitRoute(Routes.LOAN_DETAIL)
        awaitText("EMIs")
        nodesSaying("Lunch") shouldBe 1
        compose.onNodeWithContentDescription("Back").performClick()
        awaitRoute(Routes.TRANSACTION_DETAIL)

        openMenu()
        tap("Unlink from loan")
        awaitGone("EMI · Home loan")
        nodesSaying("Unlinked from loan") shouldBe 1
        stored(lunchId()).loanId shouldBe null
        trail(lunchId()) shouldBe listOf(AuditAction.CREATE, AuditAction.UPDATE, AuditAction.UPDATE)
        // The actions are back: an unlinked expense offers Link to a loan again, and no Unlink.
        openMenu()
        has("Link to a loan") shouldBe true
        has("Unlink from loan") shouldBe false
        Espresso.pressBack()
        compose.waitForIdle()

        // And the loan no longer lists it.
        compose.leaveDetail()
        compose.openMore()
        tap("Loans")
        awaitText("Home loan")
        tap("Home loan")
        awaitRoute(Routes.LOAN_DETAIL)
        awaitText("HDFC Bank")
        nodesSaying("Lunch") shouldBe 0
    }

    @Test
    fun `a deleted loan reads deleted loan, cannot be tapped and still offers Unlink`() {
        seed()
        val home = loan("Home loan")
        blocking {
            kit.loanLinks.linkEmi(lunchId(), home.meta.id)
            kit.loans.delete(home.meta.id)
        }
        show()
        openDetail("Lunch")

        compose.onNode(hasText("Loan") and hasText("EMI · deleted loan")).assertExists()
        compose
            .onNode(hasText("EMI · deleted loan") and (hasClickAction() or hasAnyAncestor(hasClickAction())))
            .assertDoesNotExist()
        tap("EMI · deleted loan")
        compose.waitForIdle()
        route() shouldBe Routes.TRANSACTION_DETAIL

        openMenu()
        has("Link to a loan") shouldBe false
        tap("Unlink from loan")
        awaitGone("EMI · deleted loan")
        stored(lunchId()).loanId shouldBe null
    }

    private fun lunchId(): TransactionId = checkNotNull(lunch)

    // --- convert

    @Test
    fun `Converted to EMI then a loan reads Converted to EMI with its name, and Home's spend drops`() {
        seed()
        loan("Home loan")
        val phone = loan("iPhone EMI")
        show()
        awaitDescription("Expense, ₹350.00")
        openDetail("Lunch")

        openMenu()
        tap("Converted to EMI")
        awaitText("Which loan did this purchase become?")
        has("Home loan") shouldBe true
        tap("iPhone EMI")
        awaitText("Converted to EMI · iPhone EMI")

        nodesSaying("Converted to EMI · iPhone EMI") shouldBe 2 // the fact, and the history's row
        stored(lunchId()).neutralisedByLoanId shouldBe phone.meta.id
        stored(lunchId()).loanId shouldBe null
        compose.onNodeWithContentDescription("Back").performClick()
        awaitDescription("Expense, ₹100.00")
    }

    @Test
    fun `New loan from this purchase opens the prefilled form, and saving converts the purchase`() {
        seed()
        show()
        openDetail("Lunch")

        openMenu()
        tap("Converted to EMI")
        awaitText("No open loans")
        tap("New loan from this purchase")
        awaitText("New loan")
        awaitText("Track upcoming EMIs")

        compose.onNode(hasText("Lender") and hasText("HDFC")).assertExists()
        compose.onNode(hasText("Amount borrowed", substring = true) and hasText("250.00")).assertExists()
        // A date or an account field is one node whose description carries its value.
        compose.onAllNodesWithContentDescription("First EMI on, Dec 15, 2026").fetchSemanticsNodes().size shouldBe 1
        compose.onAllNodesWithContentDescription("Pays from, HDFC").fetchSemanticsNodes().size shouldBe 1

        compose.onNodeWithText("EMI amount").performTextInput("4200")
        tap("Save")

        awaitRoute(Routes.TRANSACTION_DETAIL)
        awaitText("Converted to EMI · HDFC")
        val created = blocking { kit.loanRepository.allLive() }.single()
        created.principal shouldBe Paise(rs(250))
        stored(lunchId()).neutralisedByLoanId shouldBe created.meta.id
        trail(lunchId()) shouldBe listOf(AuditAction.CREATE, AuditAction.UPDATE)
    }

    // --- a stale picker

    @Test
    fun `a pick after a conversion meanwhile says to unlink first, shows the real link and logs nothing`() {
        seed()
        loan("Home loan")
        val phone = loan("iPhone EMI")
        show()
        openDetail("Lunch")
        openMenu()
        tap("Link to a loan")
        awaitText("Which loan is this an EMI of?")
        blocking { kit.loanLinks.markConverted(lunchId(), phone.meta.id) }

        tap("Home loan")

        awaitText("Unlink it from its loan first")
        awaitText("Converted to EMI · iPhone EMI")
        stored(lunchId()).loanId shouldBe null
        stored(lunchId()).neutralisedByLoanId shouldBe phone.meta.id
        database.awaitSettled()
        logLines().filter { it.contains("entity_action_failed") }.shouldBeEmpty()
    }

    @Test
    fun `a pick of a loan deleted meanwhile says it no longer exists and writes nothing`() {
        seed()
        val home = loan("Home loan")
        show()
        openDetail("Lunch")
        openMenu()
        tap("Link to a loan")
        awaitText("Which loan is this an EMI of?")
        blocking { kit.loans.delete(home.meta.id) }

        tap("Home loan")

        awaitText("That loan no longer exists")
        stored(lunchId()).loanId shouldBe null
        trail(lunchId()) shouldBe listOf(AuditAction.CREATE)
        database.awaitSettled()
        logLines().filter { it.contains("entity_action_failed") }.shouldBeEmpty()
    }

    // --- the edit form

    @Test
    fun `editing a linked expense offers no Income and logs nothing, an unlinked one still offers Income`() {
        seed()
        val home = loan("Home loan")
        blocking { kit.loanLinks.linkEmi(lunchId(), home.meta.id) }
        show()

        // The control: an unlinked expense can still become an income.
        openDetail("Bus")
        compose.editFromDetail()
        has("Income") shouldBe true
        compose.onNodeWithContentDescription("Back").performClick()
        awaitRoute(Routes.TRANSACTION_DETAIL)
        compose.leaveDetail()

        openDetail("Lunch")
        compose.editFromDetail()
        has("Income") shouldBe false
        ShadowLog.clear()
        compose.retypeAmount("250.00", "300")
        tap("Save")
        awaitDescription("Expense, ₹300.00")

        awaitText("EMI · Home loan")
        stored(lunchId()).amount shouldBe Paise(rs(300))
        stored(lunchId()).loanId shouldBe home.meta.id
        database.awaitSettled()
        logLines().filter { it.contains("entity_save_failed") }.shouldBeEmpty()
    }
}
