package dev.imagh.pft.app.ui.nav

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import dev.imagh.pft.app.data.PftDatabase
import dev.imagh.pft.app.data.QueryWorld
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
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.loan.Loan
import dev.imagh.pft.ledger.loan.LoanDraft
import dev.imagh.pft.ledger.transaction.LineDraft
import dev.imagh.pft.ledger.transaction.TransactionDraft
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.RecurringRule
import dev.imagh.pft.recurring.RuleKind
import dev.imagh.pft.recurring.RuleMode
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
import java.time.Clock
import java.time.Instant
import java.time.LocalDate

/**
 * The loan form end to end (slice F6b, plan FD13): real in-memory Room, the real navigation host and the real loan
 * services, opened from the Loans screen's add button. It asserts what is on screen and what is persisted (the stored
 * loan, its EMI rule, the waiting EMIs and the audit trail). "Today" is 8 Dec 2026 in Kolkata, so a schedule from
 * 5 Jan 2026 has twelve EMIs already due. Dates read in the test locale (en-US: "Jan 5, 2026").
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h2400dp-xxhdpi")
class LoanEditFlowTest {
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

    /** First-run references, and the default categories (the schedule's rule is in the system "Loan EMI" one). */
    private fun seed() =
        blocking {
            world.start()
            kit.categories.seedDefaults()
        }

    private fun show() {
        compose.setContent {
            val controller = rememberNavController()
            navController = controller
            PftTheme(ThemePrefs(dynamicColor = false)) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1f)) {
                    PftNavHost(
                        AppServices(database, EpochMillis.clock(), kit.auditLog),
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

    private fun tapField(description: String) = compose.onNodeWithContentDescription(description).performClick()

    private fun hasField(description: String) =
        compose.onAllNodesWithContentDescription(description).fetchSemanticsNodes().isNotEmpty()

    private fun typeInto(
        label: String,
        text: String,
    ) = compose.onNodeWithText(label).performTextInput(text)

    private fun replace(
        label: String,
        text: String,
    ) = compose.onNodeWithText(label).performTextReplacement(text)

    private fun save() = compose.onNodeWithText("Save").performClick()

    private fun route() = navController!!.currentDestination?.route

    private fun awaitRoute(route: String) =
        awaitMain {
            compose.waitForIdle()
            route() == route
        }

    private fun storedLoans(): List<Loan> = blocking { kit.loanRepository.allLive() }

    private fun scheduleOf(loan: Loan): RecurringRule? = blocking { kit.loanSchedules.scheduleOf(loan.meta.id) }

    private fun occurrenceCount() = database.rowCount("recurring_occurrence")

    private fun trail(
        type: String,
        id: String,
    ) = blocking { kit.trailOf(type, id) }.map { it.action }

    /** More, Loans, then the add button, and the form's fields (a form draws nothing until it loads). */
    private fun openForm() {
        compose.openMore()
        tap("Loans")
        awaitText("None yet")
        compose.onNodeWithContentDescription("Add loan").performClick()
        awaitText("New loan")
        awaitText("Track upcoming EMIs")
    }

    /** Picks [date] (a day in the month [monthsAhead] months from the field's date) in the date dialog of [field]. */
    private fun pickDate(
        field: String,
        monthsAhead: Int,
        date: String,
    ) {
        tapField(field)
        awaitText("OK")
        val step = if (monthsAhead > 0) "Change to next month" else "Change to previous month"
        repeat(kotlin.math.abs(monthsAhead)) { compose.onNodeWithContentDescription(step).performClick() }
        compose.onNodeWithText(date).performClick()
        tap("OK")
    }

    /** Dec 2026 back to Jan 2023: the home loan of the plan, first EMI on 5 Jan 2023. */
    private fun pickFirstEmi2023() {
        pickDate("First EMI on, Dec 8, 2026", monthsAhead = -47, date = "Thursday, January 5, 2023")
        awaitField("First EMI on, Jan 5, 2023")
    }

    private fun awaitField(description: String) =
        awaitMain {
            compose.waitForIdle()
            hasField(description)
        }

    private fun chooseAccount(name: String) {
        tapField("Pays from")
        awaitText("Choose account")
        tap(name)
        awaitGone("Choose account")
    }

    /** The plan's loan: HDFC Bank, Home loan, Rs 25,000, 240 months, 36 paid; the date and account are the caller's. */
    private fun fillHomeLoan() {
        typeInto("Lender", "HDFC Bank")
        typeInto("Name (optional)", "Home loan")
        typeInto("EMI amount", "25000")
        typeInto("Tenure in months (optional)", "240")
        replace("EMIs already paid", "36")
    }

    /** A loan with its schedule (CONFIRM, from HDFC), for the edit tests. */
    private fun seededHomeLoan(withSchedule: Boolean = true): Loan =
        blocking {
            kit.loanSchedules
                .create(
                    LoanDraft(
                        lender = "HDFC Bank",
                        name = "Home loan",
                        emiAmount = Paise(2_500_000),
                        firstEmiDate = LocalDate.of(2023, 1, 5),
                        tenureMonths = 240,
                        emisBeforeTracking = 36,
                    ),
                    if (withSchedule) EmiSchedule(world.bank.meta.id, RuleMode.CONFIRM) else null,
                    convertedPurchase = null,
                    today = today,
                )
        }

    /** More, Loans, then the form for the loan [id] the way a row's Edit will (F6c). */
    private fun openEdit(id: String) {
        compose.openMore()
        tap("Loans")
        awaitText("1 open")
        compose.runOnUiThread { navController!!.navigate(loanEdit(id)) }
        awaitText("Edit loan")
        awaitText("Lender")
    }

    // --- create

    @Test
    fun `the add button opens the form, the home loan is saved and listed and its past EMIs wait under Needs you`() {
        seed()
        show()
        openForm()
        pickFirstEmi2023()
        fillHomeLoan()
        chooseAccount("HDFC")
        // Ask me first is the default; the first unpaid EMI is 5 Jan 2026 and twelve EMIs have fallen due since.
        awaitText("First EMI to track: Jan 5, 2026")
        awaitText("12 past EMIs will wait for you")
        save()

        awaitText("₹25,000.00 a month · 36 of 240 paid")
        route() shouldBe Routes.LOANS
        val loan = storedLoans().single()
        loan.lender shouldBe "HDFC Bank"
        loan.name shouldBe "Home loan"
        loan.emiAmount shouldBe Paise(2_500_000)
        loan.firstEmiDate shouldBe LocalDate.of(2023, 1, 5)
        loan.tenureMonths shouldBe 240
        loan.emisBeforeTracking shouldBe 36
        val rule = scheduleOf(loan)!!
        rule.kind shouldBe RuleKind.EMI
        rule.startDate shouldBe LocalDate.of(2026, 1, 5)
        rule.maxCount shouldBe 204
        rule.accountId shouldBe world.bank.meta.id
        rule.mode shouldBe RuleMode.CONFIRM
        // The catch-up ran before the form closed: the waiting EMIs are in Needs you at once.
        occurrenceCount() shouldBe 12L
        database.rowCount("ledger_transaction") shouldBe 0L
        trail("loan", loan.meta.id.value) shouldBe listOf(AuditAction.CREATE)

        compose.onNodeWithContentDescription("Back").performClick()
        awaitText("Categories")
        tap("Recurring")
        awaitText("Needs you")
        compose.onNodeWithText("Due Jan 5").assertIsDisplayed()
    }

    @Test
    fun `Add automatically adds the past EMIs as transactions when the loan is saved`() {
        seed()
        show()
        openForm()
        pickFirstEmi2023()
        fillHomeLoan()
        chooseAccount("HDFC")
        tap("Add automatically")
        awaitText("12 past EMIs will be added now")
        save()

        awaitText("₹25,000.00 a month · 48 of 240 paid")
        database.rowCount("ledger_transaction") shouldBe 12L
        scheduleOf(storedLoans().single())!!.mode shouldBe RuleMode.AUTO
    }

    @Test
    fun `EMIs already paid of 240 in a 240 month loan and a tenure of 601 are each refused on their own field`() {
        seed()
        show()
        openForm()
        typeInto("Lender", "HDFC Bank")
        typeInto("EMI amount", "25000")
        chooseAccount("HDFC")
        typeInto("Tenure in months (optional)", "601")
        val auditBefore = database.rowCount("audit_entry")
        save()

        awaitText("Enter a whole number from 1 to 600")
        has("Enter a whole number from 0 to 239") shouldBe false
        storedLoans() shouldBe emptyList()

        replace("Tenure in months (optional)", "240")
        replace("EMIs already paid", "240")
        save()

        awaitText("Enter a whole number from 0 to 239")
        has("Enter a whole number from 1 to 600") shouldBe false
        storedLoans() shouldBe emptyList()
        database.rowCount("audit_entry") shouldBe auditBefore
    }

    @Test
    fun `a rate of 8_555 is refused with its message and a rate of 0 is saved`() {
        seed()
        show()
        openForm()
        typeInto("Lender", "HDFC Bank")
        typeInto("EMI amount", "25000")
        compose.onNode(isToggleable()).performClick()
        typeInto("Interest rate (optional)", "8.555")
        save()

        awaitText("Enter a rate from 0 to 100 with at most two decimals")
        storedLoans() shouldBe emptyList()

        replace("Interest rate (optional)", "0")
        save()

        awaitMain {
            compose.waitForIdle()
            storedLoans().size == 1
        }
        storedLoans().single().interestRateBps shouldBe 0
    }

    @Test
    fun `a loan account fragment of 12a4 is refused and 1234 is saved`() {
        seed()
        show()
        openForm()
        typeInto("Lender", "HDFC Bank")
        typeInto("EMI amount", "25000")
        compose.onNode(isToggleable()).performClick()
        typeInto("Loan account, last 4 digits (optional)", "12a4")
        save()

        awaitText("Enter exactly 4 digits")
        storedLoans() shouldBe emptyList()

        replace("Loan account, last 4 digits (optional)", "1234")
        save()

        awaitMain {
            compose.waitForIdle()
            storedLoans().size == 1
        }
        storedLoans().single().accountFragment shouldBe "1234"
    }

    @Test
    fun `with Track upcoming EMIs off the loan is saved with no rule, and the account and mode are gone`() {
        seed()
        show()
        openForm()
        typeInto("Lender", "HDFC Bank")
        typeInto("EMI amount", "25000")
        hasField("Pays from") shouldBe true

        compose.onNode(isToggleable()).performClick()

        awaitMain {
            compose.waitForIdle()
            !hasField("Pays from")
        }
        has("Ask me first") shouldBe false
        save()

        awaitMain {
            compose.waitForIdle()
            storedLoans().size == 1
        }
        awaitRoute(Routes.LOANS)
        scheduleOf(storedLoans().single()) shouldBe null
        database.rowCount("recurring_rule") shouldBe 0L
        occurrenceCount() shouldBe 0L
    }

    @Test
    fun `a first unpaid EMI more than a year old shows Set how many EMIs were already paid on that field`() {
        seed()
        show()
        openForm()
        pickFirstEmi2023()
        typeInto("Lender", "HDFC Bank")
        typeInto("EMI amount", "25000")
        chooseAccount("HDFC")
        // 0 paid: the schedule would start on 5 Jan 2023. The preview has nothing true to say.
        has("First EMI to track: Jan 5, 2023") shouldBe false
        save()

        awaitText("Set how many EMIs were already paid")
        storedLoans() shouldBe emptyList()
        database.rowCount("recurring_rule") shouldBe 0L

        replace("EMIs already paid", "36")
        awaitText("First EMI to track: Jan 5, 2026")
        save()

        awaitText("₹25,000.00 a month · 36 paid")
        storedLoans().size shouldBe 1
    }

    @Test
    fun `no account chosen is refused on Pays from`() {
        seed()
        show()
        openForm()
        typeInto("Lender", "HDFC Bank")
        typeInto("EMI amount", "25000")
        save()

        // The field is one button over a read-only text field, so its error is the button's semantic error.
        awaitMain {
            compose.waitForIdle()
            compose
                .onNodeWithContentDescription("Pays from")
                .fetchSemanticsNode()
                .config
                .getOrNull(SemanticsProperties.Error) == "Required"
        }
        storedLoans() shouldBe emptyList()
    }

    // --- convert a purchase (F7a)

    @Test
    fun `the convert argument opens the new loan form prefilled from the purchase, and saving converts it`() {
        seed()
        val purchase =
            blocking {
                kit.transactions
                    .create(
                        TransactionDraft(
                            TransactionType.EXPENSE,
                            Paise(QueryWorld.rs(49_999)),
                            QueryWorld.ist(2026, 12, 3, 14, 0),
                            world.bank.meta.id,
                            title = "Phone",
                            lines = listOf(LineDraft(null, Paise(QueryWorld.rs(49_999)), null)),
                        ),
                    ).transaction
            }
        show()
        compose.openMore()
        tap("Loans")
        awaitText("None yet")

        compose.runOnUiThread { navController!!.navigate(loanEdit(convert = purchase.meta.id.value)) }
        awaitText("New loan")
        awaitText("Track upcoming EMIs")

        compose.onNode(hasText("Lender") and hasText("HDFC")).assertIsDisplayed()
        compose.onNode(hasText("Amount borrowed", substring = true) and hasText("49,999.00")).assertIsDisplayed()
        hasField("First EMI on, Jan 3, 2027") shouldBe true
        hasField("Pays from, HDFC") shouldBe true

        typeInto("EMI amount", "4200")
        save()

        awaitText("₹4,200.00 a month · 0 paid")
        val loan = storedLoans().single()
        loan.principal shouldBe Paise(QueryWorld.rs(49_999))
        blocking { kit.transactionRepository.get(purchase.meta.id) }!!.neutralisedByLoanId shouldBe loan.meta.id
        trail("ledger_transaction", purchase.meta.id.value) shouldBe listOf(AuditAction.CREATE, AuditAction.UPDATE)
    }

    @Test
    fun `a convert argument that names nothing convertible opens the ordinary empty form`() {
        seed()
        show()
        compose.openMore()
        tap("Loans")
        awaitText("None yet")

        compose.runOnUiThread { navController!!.navigate(loanEdit(convert = "not-a-transaction")) }
        awaitText("New loan")
        awaitText("Track upcoming EMIs")

        has("HDFC") shouldBe false
        hasField("First EMI on, Dec 8, 2026") shouldBe true
    }

    // --- edit

    @Test
    fun `editing shows the first EMI and EMIs paid as facts, and a new amount is one loan and one rule UPDATE`() {
        seed()
        val loan = seededHomeLoan()
        val rule = scheduleOf(loan)!!
        show()
        openEdit(loan.meta.id.value)

        compose.onNode(hasText("First EMI on") and hasText("Jan 5, 2023")).assertIsDisplayed()
        compose.onNode(hasText("EMIs already paid") and hasText("36")).assertIsDisplayed()
        compose.onAllNodes(hasText("EMIs already paid") and hasSetTextAction()).fetchSemanticsNodes().size shouldBe 0
        hasField("First EMI on, Jan 5, 2023") shouldBe false
        // The schedule keeps its account and mode, switched on and not changeable here.
        compose.onNodeWithText("EMI schedule").assertIsDisplayed()
        hasField("Pays from, HDFC") shouldBe true
        has("First EMI to track: Jan 5, 2026") shouldBe false

        replace("EMI amount", "26000")
        save()

        awaitRoute(Routes.LOANS)
        awaitText("₹26,000.00 a month · 36 of 240 paid")
        val stored = storedLoans().single()
        stored.emiAmount shouldBe Paise(2_600_000)
        stored.firstEmiDate shouldBe LocalDate.of(2023, 1, 5)
        stored.emisBeforeTracking shouldBe 36
        scheduleOf(stored)!!.amount shouldBe Paise(2_600_000)
        trail("loan", loan.meta.id.value) shouldBe listOf(AuditAction.CREATE, AuditAction.UPDATE)
        trail("recurring_rule", rule.meta.id.value) shouldBe listOf(AuditAction.CREATE, AuditAction.UPDATE)
    }

    @Test
    fun `a loan with no EMI schedule shows no schedule section when edited`() {
        seed()
        val loan = seededHomeLoan(withSchedule = false)
        show()
        openEdit(loan.meta.id.value)

        has("EMI schedule") shouldBe false
        has("Track upcoming EMIs") shouldBe false
        hasField("Pays from") shouldBe false
        compose.onNode(hasText("EMI amount") and hasSetTextAction()).assertIsDisplayed()
    }

    @Test
    fun `a loan id that does not exist closes the form without drawing it`() {
        seed()
        seededHomeLoan()
        show()
        compose.openMore()
        tap("Loans")
        awaitText("1 open")

        compose.runOnUiThread { navController!!.navigate(loanEdit("no-such-loan")) }

        awaitRoute(Routes.LOANS)
        has("Lender") shouldBe false
        has("Edit loan") shouldBe false
        // Positive control: the list is the screen now.
        compose.onNodeWithContentDescription("Add loan").assertIsDisplayed()
    }
}
