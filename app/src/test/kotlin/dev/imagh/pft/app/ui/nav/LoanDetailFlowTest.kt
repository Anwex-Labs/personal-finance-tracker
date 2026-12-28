package dev.imagh.pft.app.ui.nav

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import dev.imagh.pft.app.data.PftDatabase
import dev.imagh.pft.app.data.QueryWorld
import dev.imagh.pft.app.data.QueryWorld.Companion.ist
import dev.imagh.pft.app.data.common.EpochMillis
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.log.SafeLog
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.app.testing.closeWhenIdle
import dev.imagh.pft.app.testing.testAppLock
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.ledger.audit.AuditEntry
import dev.imagh.pft.ledger.audit.AuditLog
import dev.imagh.pft.ledger.loan.Loan
import dev.imagh.pft.ledger.loan.LoanDraft
import dev.imagh.pft.ledger.transaction.TransactionDraft
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.TxnState
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.OccurrenceState
import dev.imagh.pft.recurring.RecurringRule
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.RuleStatus
import dev.imagh.pft.recurring.loan.EmiSchedule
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

/**
 * The loan detail end to end (slice F6c, plan FD13): real in-memory Room, the real navigation host and the real loan
 * services, with loans, their schedules and their linked EMIs made through the services. It asserts what is on
 * screen and what is stored (the loan, its rule, the occurrences, the linked transactions), never that anything was
 * called. "Today" is 8 Dec 2026 in Kolkata. Dates and amounts read in the test locale (en-US, Indian grouping,
 * always two decimals).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h2400dp-xxhdpi")
class LoanDetailFlowTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val database: PftDatabase = TestDatabase.create()
    private val kit = RoomTestKit(database)
    private val world = QueryWorld(kit)
    private val today = LocalDate.of(2026, 12, 8)
    private val now = Clock.fixed(Instant.parse("2026-12-08T04:30:00Z"), RoomTestKit.ZONE)
    private var navController: NavHostController? = null

    @After
    fun closeDatabase() = database.closeWhenIdle()

    private fun <T> blocking(block: suspend () -> T): T = runBlocking { block() }

    /** First-run references and the default categories (a schedule's rule is in the system "Loan EMI" one). */
    private fun seed() =
        blocking {
            world.start()
            kit.categories.seedDefaults()
        }

    /**
     * The plan's home loan: HDFC Bank, ending 1234, Rs 25,000 from 5 Jan 2023, 240 months, 36 paid before tracking,
     * with [linked] EMIs recorded by hand (titled "Instalment 01", "Instalment 02", ... one a day from 1 Oct 2026)
     * and, unless [schedule] is null, its schedule paying from HDFC (asks first).
     */
    private fun homeLoan(
        linked: Int = 2,
        schedule: EmiSchedule? = EmiSchedule(world.bank.meta.id, RuleMode.CONFIRM),
        first: LocalDate = LocalDate.of(2023, 1, 5),
        tenure: Int = 240,
        before: Int = 36,
    ): Loan =
        blocking {
            val loan =
                kit.loanSchedules.create(
                    LoanDraft(
                        lender = "HDFC Bank",
                        name = "Home loan",
                        accountFragment = "1234",
                        emiAmount = Paise(2_500_000),
                        firstEmiDate = first,
                        tenureMonths = tenure,
                        emisBeforeTracking = before,
                        principal = Paise(500_000_000),
                        interestRateBps = 855,
                    ),
                    schedule,
                    convertedPurchase = null,
                    today = today,
                )
            repeat(linked) { index ->
                linkEmi(
                    loan,
                    "Instalment %02d".format(index + 1),
                    ist(2026, 10, 1).plusSeconds(
                        index * DAY,
                    ),
                )
            }
            loan
        }

    private suspend fun linkEmi(
        loan: Loan,
        title: String,
        at: Instant,
    ) {
        val saved =
            kit.transactions.create(
                TransactionDraft(
                    TransactionType.EXPENSE,
                    Paise(2_500_000),
                    at,
                    world.bank.meta.id,
                    title = title,
                    lines = listOf(world.item(2_500_000)),
                ),
            )
        kit.loanLinks.linkEmi(saved.transaction.meta.id, loan.meta.id)
    }

    private fun show(auditLog: AuditLog = kit.auditLog) {
        compose.setContent {
            val controller = rememberNavController()
            navController = controller
            PftTheme(ThemePrefs(dynamicColor = false)) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1f)) {
                    PftNavHost(
                        AppServices(database, EpochMillis.clock(), auditLog),
                        hasIdentity = true,
                        lock = testAppLock(),
                        navController = controller,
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

    private fun awaitGone(text: String) =
        awaitMain {
            compose.waitForIdle()
            !has(text)
        }

    private fun tap(text: String) = compose.onNodeWithText(text).performClick()

    private fun route() = navController!!.currentDestination?.route

    private fun awaitRoute(route: String) =
        awaitMain {
            compose.waitForIdle()
            route() == route
        }

    private fun tapMenu(item: String) {
        compose.onNodeWithContentDescription("More options").performClick()
        tap(item)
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

    private fun storedLoan(loan: Loan): Loan? =
        blocking {
            kit.loanRepository.allLive().firstOrNull {
                it.meta.id ==
                    loan.meta.id
            }
        }

    private fun ruleOf(loan: Loan): RecurringRule? = blocking { kit.loanSchedules.scheduleOf(loan.meta.id) }

    private fun linked(loan: Loan) = blocking { kit.transactionRepository.linkedToLoan(loan.meta.id) }

    private fun occurrences(loan: Loan) = blocking { kit.occurrenceRepository.forRule(ruleOf(loan)!!.meta.id) }

    /** More, Loans, then the loan's row; waits for the detail to have read (its subtitle). */
    private fun openDetail(subtitle: String = "HDFC Bank ··1234") {
        compose.openMore()
        tap("Loans")
        awaitText("1 open")
        tap("Home loan")
        awaitText(subtitle)
    }

    // --- the header and what it says

    @Test
    fun `tapping a loan opens its detail with its header, its progress and what was paid before tracking`() {
        seed()
        homeLoan()
        show()
        openDetail()

        route() shouldBe Routes.LOAN_DETAIL
        compose.tabCount() shouldBe 0
        compose.onNodeWithText("Home loan").assertIsDisplayed()
        compose.onNodeWithText("HDFC Bank ··1234").assertIsDisplayed()
        // The hero, with its caption.
        compose.onNodeWithContentDescription("Expense, ₹25,000.00").assertIsDisplayed()
        compose.onNodeWithText("a month").assertIsDisplayed()
        // 36 before tracking and 2 linked make 38 of 240; 202 are left at 25,000.
        compose.onNodeWithContentDescription("Progress 15%").assertIsDisplayed()
        compose.onNodeWithText("38 of 240 EMIs paid · ₹50,50,000.00 left · last EMI Dec 2042").assertIsDisplayed()
        compose.onNodeWithText("Includes 36 EMIs paid before tracking").assertIsDisplayed()
        // Each said once: the title, the progress line and the meter.
        nodesSaying("38 of 240 EMIs paid") shouldBe 1
        nodesSaying("Progress 15%") shouldBe 1
        nodesSaying("HDFC Bank ··1234") shouldBe 1
    }

    @Test
    fun `the facts list the loan's lender, amount borrowed, rate, first EMI, tenure and schedule`() {
        seed()
        homeLoan()
        show()
        openDetail()

        listOf(
            "Lender" to "HDFC Bank",
            "Principal" to "₹50,00,000.00",
            "Interest rate" to "8.55%",
            "First EMI" to "Jan 5, 2023",
            "Tenure" to "240 months",
            "Schedule" to "Pays from HDFC · asks you",
        ).forEach { (label, value) ->
            compose.onNodeWithText(label).assertIsDisplayed()
            compose.onNodeWithText(value).assertIsDisplayed()
        }
    }

    @Test
    fun `the Next EMI row says when it is due and Back returns to the Loans list`() {
        seed()
        homeLoan()
        show()
        openDetail()

        compose.onNodeWithText("Next EMI Jan 5, 2027").assertIsDisplayed()
        compose.onNodeWithText("Confirm early").assertIsDisplayed()
        compose.onNodeWithText("Skip").assertIsDisplayed()

        compose.onNodeWithContentDescription("Back").performClick()
        awaitRoute(Routes.LOANS)
        awaitText("1 open")
    }

    // --- the next EMI

    @Test
    fun `Confirm early adds a linked verified EMI and the EMIs list, the meter and the next date update`() {
        seed()
        val loan = homeLoan()
        show()
        openDetail()
        nodesSaying("Instalment 01") shouldBe 1
        // The hero, the two EMI rows and the History's "Created" entry (it says "EMI ₹25,000.00").
        nodesSaying("₹25,000.00") shouldBe 4
        linked(loan).size shouldBe 2

        tap("Confirm early")
        awaitText("Due Jan 5, 2027")
        tap("Confirm")

        awaitText("Next EMI Feb 5, 2027")
        awaitText("39 of 240 EMIs paid · ₹50,25,000.00 left · last EMI Dec 2042")
        compose.onNodeWithContentDescription("Progress 16%").assertIsDisplayed()
        val added = linked(loan).single { it.title?.startsWith("Instalment") != true }
        added.state shouldBe TxnState.VERIFIED
        added.amount shouldBe Paise(2_500_000)
        linked(loan).size shouldBe 3
        occurrences(loan).single().state shouldBe OccurrenceState.CREATED
        // Three rows under EMIs now: the two by hand and the confirmed one, which comes first (it is the newest).
        compose.onNodeWithText("EMIs").assertIsDisplayed()
        // The hero, three rows and the History's "Created" entry say the EMI; the two by hand are still there.
        nodesSaying("₹25,000.00") shouldBe 5
        nodesSaying("Instalment ") shouldBe 2
    }

    @Test
    fun `Skip on the next EMI skips it without a transaction and the next date moves on`() {
        seed()
        val loan = homeLoan()
        show()
        openDetail()

        // The next EMI's own Skip (the sheet's is not open yet).
        tap("Skip")
        awaitText("Due Jan 5, 2027")
        // Two Skip buttons now: the row's, and the sheet's (the sheet is a window of its own, its node comes last).
        compose.onAllNodesWithText("Skip").fetchSemanticsNodes().size shouldBe 2
        compose.onAllNodesWithText("Skip")[1].performClick()

        awaitText("Next EMI Feb 5, 2027")
        occurrences(loan).single().state shouldBe OccurrenceState.SKIPPED
        linked(loan).size shouldBe 2
        compose.onNodeWithText("38 of 240 EMIs paid · ₹50,50,000.00 left · last EMI Dec 2042").assertIsDisplayed()
    }

    // --- the EMIs and the purchase converted into the loan

    @Test
    fun `the EMIs are listed newest first, each row once, and a tap opens the transaction`() {
        seed()
        homeLoan()
        show()
        openDetail()

        compose.onNodeWithText("EMIs").assertIsDisplayed()
        nodesSaying("Instalment 01") shouldBe 1
        nodesSaying("Instalment 02") shouldBe 1
        val newest = row("Instalment 02").fetchSemanticsNode().positionInRoot.y
        val oldest = row("Instalment 01").fetchSemanticsNode().positionInRoot.y
        (newest < oldest) shouldBe true
        has("and 0 earlier") shouldBe false

        row("Instalment 02").performClick()
        awaitRoute(Routes.TRANSACTION_DETAIL)
        awaitText("Instalment 02")
    }

    @Test
    fun `a loan with more than 24 EMIs lists the newest 24 and says how many are earlier`() {
        seed()
        val loan = homeLoan(linked = 0, schedule = null)
        blocking {
            repeat(
                26,
            ) { index -> linkEmi(loan, "Instalment %02d".format(index + 1), ist(2026, 1, 1).plusSeconds(index * DAY)) }
        }
        show()
        openDetail()

        awaitText("and 2 earlier")
        nodesSaying("Instalment 26") shouldBe 1
        nodesSaying("Instalment 03") shouldBe 1
        // The two oldest are not listed, and the line is plain text, not a control.
        nodesSaying("Instalment 02") shouldBe 0
        nodesSaying("Instalment 01") shouldBe 0
        nodesSaying("Instalment ") shouldBe 24
        compose
            .onAllNodes(hasText("and 2 earlier") and (hasClickAction() or hasAnyAncestor(hasClickAction())))
            .fetchSemanticsNodes()
            .size shouldBe 0
    }

    @Test
    fun `a purchase converted into the loan has its own section and a tap opens it`() {
        seed()
        val loan = homeLoan(linked = 0)
        blocking {
            val saved =
                kit.transactions.create(
                    TransactionDraft(
                        TransactionType.EXPENSE,
                        Paise(4_500_000),
                        ist(2026, 6, 14),
                        world.bank.meta.id,
                        title = "Kitchen",
                        lines = listOf(world.item(4_500_000)),
                    ),
                )
            kit.loanLinks.markConverted(saved.transaction.meta.id, loan.meta.id)
        }
        show()
        openDetail()

        compose.onNodeWithText("Converted purchase").assertIsDisplayed()
        nodesSaying("Kitchen") shouldBe 1
        row("Kitchen").performClick()

        awaitRoute(Routes.TRANSACTION_DETAIL)
    }

    // --- setting up the schedule

    @Test
    fun `a loan with no schedule offers Set up EMI schedule, which opens the form's schedule and saves it`() {
        seed()
        val loan = homeLoan(linked = 0, schedule = null)
        show()
        openDetail()
        has("Next EMI Jan 5, 2027") shouldBe false

        tap("Set up EMI schedule")
        awaitText("Track upcoming EMIs")

        // The loan's fields are facts, and the preview is the form's own.
        route() shouldBe Routes.LOAN_EDIT
        awaitText("First EMI to track: Jan 5, 2026")
        awaitText("12 past EMIs will wait for you")
        compose.onNodeWithContentDescription("Pays from").performClick()
        awaitText("Choose account")
        tap("HDFC")
        awaitGone("Choose account")
        tap("Save")

        awaitRoute(Routes.LOAN_DETAIL)
        awaitText("Next EMI Jan 5, 2027")
        has("Set up EMI schedule") shouldBe false
        ruleOf(loan)!!.startDate shouldBe LocalDate.of(2026, 1, 5)
        occurrences(loan).size shouldBe 12
    }

    @Test
    fun `a loan whose first EMIs were recorded by hand starts its schedule after them and adds none twice`() {
        seed()
        // A 12 month loan from 5 Jan 2026 with the first three EMIs already linked: the schedule starts on 5 Apr.
        val loan = homeLoan(linked = 0, schedule = null, first = LocalDate.of(2026, 1, 5), tenure = 12, before = 0)
        blocking {
            listOf(1, 2, 3).forEach { month -> linkEmi(loan, "Instalment 0$month", ist(2026, month, 5)) }
        }
        show()
        openDetail()
        awaitText("3 of 12 EMIs paid · ₹2,25,000.00 left · last EMI Dec 2026")

        tap("Set up EMI schedule")
        awaitText("First EMI to track: Apr 5, 2026")
        awaitText("9 past EMIs will wait for you")
        compose.onNodeWithContentDescription("Pays from").performClick()
        awaitText("Choose account")
        tap("HDFC")
        awaitGone("Choose account")
        tap("Save")

        awaitRoute(Routes.LOAN_DETAIL)
        awaitText("3 of 12 EMIs paid · ₹2,25,000.00 left · last EMI Dec 2026")
        ruleOf(loan)!!.startDate shouldBe LocalDate.of(2026, 4, 5)
        // The nine waiting dates are Apr to Dec; the three linked EMIs are not asked for again.
        occurrences(loan).map { it.dueDate.monthValue }.sorted() shouldBe (4..12).toList()
        linked(loan).size shouldBe 3
        database.rowCount("ledger_transaction") shouldBe 3L
        has("Set up EMI schedule") shouldBe false
    }

    @Test
    fun `a first EMI too long ago to schedule says so in the form instead of a preview`() {
        seed()
        // First EMI on 5 Jan 2025 with nothing paid: the first EMI to track is almost two years back.
        homeLoan(linked = 0, schedule = null, first = LocalDate.of(2025, 1, 5), tenure = 36, before = 0)
        show()
        openDetail()

        tap("Set up EMI schedule")

        awaitText("The first EMI to track is too long ago to schedule.")
        has("First EMI to track: Jan 5, 2025") shouldBe false
    }

    @Test
    fun `only schedule=1 opens the form in schedule mode, any other text opens the ordinary edit form`() {
        seed()
        val loan = homeLoan(linked = 0, schedule = null)
        show()
        openDetail()

        compose.runOnUiThread { navController!!.navigate("loans/edit?id=${loan.meta.id.value}&schedule=true") }

        awaitText("Edit loan")
        awaitText("Lender")
        has("Set up EMI schedule") shouldBe false
        has("Track upcoming EMIs") shouldBe false
    }

    // --- close, reopen, delete

    @Test
    fun `Close shows Closed and cancels the schedule, and Reopen resumes it`() {
        seed()
        val loan = homeLoan()
        show()
        openDetail()
        compose.onAllNodesWithText("Closed").fetchSemanticsNodes().size shouldBe 0

        tapMenu("Close loan")

        awaitText("Closed")
        awaitGone("Next EMI Jan 5, 2027")
        storedLoan(loan)!!.closedOn shouldBe today
        ruleOf(loan)!!.status shouldBe RuleStatus.CANCELLED
        // A closed loan offers Reopen, not Close.
        compose.onNodeWithContentDescription("More options").performClick()
        awaitText("Reopen loan")
        has("Close loan") shouldBe false
        tap("Reopen loan")

        awaitText("Next EMI Jan 5, 2027")
        awaitGone("Closed")
        storedLoan(loan)!!.closedOn shouldBe null
        ruleOf(loan)!!.status shouldBe RuleStatus.ACTIVE
    }

    @Test
    fun `Delete goes back to the list with Undo, and Undo brings the loan and its schedule back`() {
        seed()
        val loan = homeLoan()
        show()
        openDetail()

        tapMenu("Delete loan")

        awaitText("Loan deleted")
        awaitRoute(Routes.LOANS)
        awaitText("None yet")
        storedLoan(loan) shouldBe null
        ruleOf(loan) shouldBe null
        tap("Undo")

        awaitText("1 open")
        storedLoan(loan)!!.meta.id shouldBe loan.meta.id
        ruleOf(loan)!!.status shouldBe RuleStatus.ACTIVE
        // The offer is over: nothing asks again.
        has("Loan deleted") shouldBe false
    }

    @Test
    fun `an Undo that has expired is not offered again when the list is shown again`() {
        seed()
        val loan = homeLoan()
        show()
        openDetail()
        tapMenu("Delete loan")
        awaitText("Loan deleted")
        awaitText("None yet")

        // Leave the list for the form and come back: the delete stands and Undo is gone.
        compose.onNodeWithContentDescription("Add loan").performClick()
        awaitText("New loan")
        compose.onNodeWithContentDescription("Back").performClick()
        awaitText("None yet")

        has("Loan deleted") shouldBe false
        storedLoan(loan) shouldBe null
    }

    // --- all paid

    @Test
    fun `an all paid loan says All paid and offers Close loan, and never closes by itself`() {
        seed()
        val loan = homeLoan(linked = 1, schedule = null, first = LocalDate.of(2026, 1, 5), tenure = 12, before = 11)
        show()
        openDetail()

        awaitText("All paid")
        compose.onNodeWithText("Close loan").assertIsDisplayed()
        compose.onNodeWithContentDescription("Progress 100%").assertIsDisplayed()
        // Nothing to set up and nothing closed: still open until the user closes it.
        has("Set up EMI schedule") shouldBe false
        has("Closed") shouldBe false
        storedLoan(loan)!!.closedOn shouldBe null

        tap("Close loan")

        awaitText("Closed")
        awaitGone("All paid")
        storedLoan(loan)!!.closedOn shouldBe today
    }

    // --- a loan that is not there

    @Test
    fun `a route id that does not exist pops back with a fixed notice`() {
        seed()
        show()
        compose.openMore()
        tap("Loans")
        awaitText("None yet")

        compose.runOnUiThread { navController!!.navigate(loanDetail("no such loan")) }

        awaitText("That loan no longer exists")
        route() shouldBe Routes.LOANS
        compose.onNodeWithText("None yet").assertIsDisplayed()
    }

    @Test
    fun `a loan deleted elsewhere while its detail is open pops back with the notice on the next resume`() {
        seed()
        val loan = homeLoan()
        show()
        openDetail()
        blocking { kit.loanSchedules.delete(loan.meta.id) }

        // Opening the form (which finds no loan and pops) and returning resumes the detail.
        tap("Edit")

        awaitText("That loan no longer exists")
        route() shouldBe Routes.LOANS
    }

    // --- editing

    @Test
    fun `Edit opens the loan form for this loan and saving returns to the detail, which shows the change`() {
        seed()
        homeLoan()
        show()
        openDetail()

        tap("Edit")
        awaitText("Edit loan")
        awaitText("Lender")
        route() shouldBe Routes.LOAN_EDIT
        tap("Save")

        awaitRoute(Routes.LOAN_DETAIL)
        compose.onNodeWithText("HDFC Bank ··1234").assertIsDisplayed()
    }

    // --- a write that fails

    @Test
    fun `a failed Close says so in a snackbar, changes nothing, logs only enums, and a retry works`() {
        seed()
        val loan = homeLoan()
        val audit = FailsOnDemand(kit.auditLog)
        show(audit)
        openDetail()
        ShadowLog.clear()
        audit.failure = IllegalStateException("boom: secret detail")

        tapMenu("Close loan")

        awaitText("Couldn't close the loan. Try again.")
        storedLoan(loan)!!.closedOn shouldBe null
        ruleOf(loan)!!.status shouldBe RuleStatus.ACTIVE
        compose.onNodeWithText("Edit").assertIsEnabled()
        ShadowLog.getLogs().filter { it.tag == SafeLog.TAG }.map { it.msg } shouldBe
            listOf("entity_action_failed kind=LOAN action=CLOSE")

        audit.failure = null
        tapMenu("Close loan")

        awaitText("Closed")
        storedLoan(loan)!!.closedOn shouldBe today
    }

    @Test
    fun `a failed Undo of a delete says so on the list and the loan stays deleted`() {
        seed()
        val loan = homeLoan()
        val audit = FailsOnDemand(kit.auditLog)
        show(audit)
        openDetail()
        tapMenu("Delete loan")
        awaitText("Loan deleted")
        ShadowLog.clear()
        audit.failure = IllegalStateException("boom: secret detail")

        tap("Undo")

        awaitText("Couldn't undo. Try again.")
        storedLoan(loan) shouldBe null
        ShadowLog.getLogs().filter { it.tag == SafeLog.TAG }.map { it.msg } shouldBe
            listOf("entity_action_failed kind=LOAN action=RESTORE")
    }

    /** The real audit log until a test sets [failure]; then every append throws it and Room rolls the write back. */
    private class FailsOnDemand(
        private val real: AuditLog,
    ) : AuditLog {
        var failure: Throwable? = null

        override suspend fun append(entry: AuditEntry) {
            failure?.let { throw it }
            real.append(entry)
        }
    }

    private companion object {
        /** A day, in seconds, to space the hand-made EMIs. */
        const val DAY = 86_400L
    }
}
