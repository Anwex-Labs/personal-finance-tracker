package dev.imagh.pft.app.ui.nav

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import dev.imagh.pft.app.data.PftDatabase
import dev.imagh.pft.app.data.QueryWorld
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
import dev.imagh.pft.ledger.audit.AuditEntry
import dev.imagh.pft.ledger.audit.AuditLog
import dev.imagh.pft.ledger.loan.LoanDraft
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.TxnSource
import dev.imagh.pft.ledger.transaction.TxnState
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.OccurrenceState
import dev.imagh.pft.recurring.RecurringRule
import dev.imagh.pft.recurring.RecurringRuleDraft
import dev.imagh.pft.recurring.RuleKind
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.loan.EmiSchedule
import dev.imagh.pft.recurring.schedule.Frequency
import dev.imagh.pft.recurring.schedule.RecurrenceSchedule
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
 * The Recurring screen end to end (slice E E4b, plan ED14-ED16): real in-memory Room, the real navigation host and the
 * real services, with rules seeded and caught up through the services (the foreground trigger is not attached; the
 * test calls `catchUp` itself, as ED14 says). It asserts what is on screen and what is persisted (the transaction, the
 * occurrence and its audit trail), never that anything was called. "Today" is 8 Dec 2026 in Kolkata. Dates read in
 * the test locale (en-US).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h1400dp-xxhdpi")
class RecurringFlowTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val database: PftDatabase = TestDatabase.create()
    private val kit = RoomTestKit(database)
    private val world = QueryWorld(kit)
    private val zone = RoomTestKit.ZONE
    private val today = LocalDate.of(2026, 12, 8)
    private val now = Clock.fixed(Instant.parse("2026-12-08T04:30:00Z"), zone)

    /** The foreground trigger's run counter, which the test ticks after calling `catchUp` itself. */
    private val runs = MutableStateFlow(0)
    private var navController: NavHostController? = null

    @After
    fun closeDatabase() = database.closeWhenIdle()

    private fun <T> blocking(block: suspend () -> T): T = runBlocking { block() }

    private fun start() {
        blocking { world.start() }
    }

    private fun rule(
        name: String,
        mode: RuleMode = RuleMode.CONFIRM,
        kind: RuleKind = RuleKind.RECURRING,
        start: LocalDate = LocalDate.of(2026, 12, 1),
        rupees: Long = 25_000,
        type: TransactionType = TransactionType.EXPENSE,
    ): RecurringRule =
        blocking {
            kit.recurring.create(
                RecurringRuleDraft(
                    name = name,
                    kind = kind,
                    type = type,
                    amount = Paise(rupees * 100),
                    accountId = world.bank.meta.id,
                    toAccountId = null,
                    categoryId = world.groceries.meta.id,
                    tagIds = emptySet(),
                    schedule = RecurrenceSchedule(Frequency.MONTHLY, 1, start, null, null),
                    mode = mode,
                ),
                today,
            )
        }

    /** A home loan with an EMI schedule (asks first, from [start]); returns its EMI rule, named as the loan is. */
    private fun emiRule(
        start: LocalDate = LocalDate.of(2026, 12, 1),
        mode: RuleMode = RuleMode.CONFIRM,
    ): RecurringRule =
        blocking {
            kit.categories.seedDefaults()
            val loan =
                kit.loanSchedules.create(
                    LoanDraft(
                        lender = "HDFC Bank",
                        name = "Home loan",
                        accountFragment = null,
                        emiAmount = Paise(2_500_000),
                        firstEmiDate = start,
                        tenureMonths = 240,
                        emisBeforeTracking = 0,
                        principal = null,
                        interestRateBps = null,
                    ),
                    EmiSchedule(world.bank.meta.id, mode),
                    convertedPurchase = null,
                    today = today,
                )
            checkNotNull(kit.loanSchedules.scheduleOf(loan.meta.id))
        }

    private fun route() = navController!!.currentDestination?.route

    private fun catchUp() = blocking { kit.recurringCatchUp.catchUp(today, zone) }

    private fun show(auditLog: AuditLog = RoomAuditLog(database.auditDao())) {
        compose.setContent {
            val navController = rememberNavController()
            this.navController = navController
            PftTheme(ThemePrefs(dynamicColor = false)) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1f)) {
                    PftNavHost(
                        AppServices(database, EpochMillis.clock(), auditLog),
                        hasIdentity = true,
                        lock = testAppLock(),
                        navController = navController,
                        clock = { now },
                        catchUpRuns = runs,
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

    /**
     * Taps the waiting date of [name]: a rule with a waiting date is on screen twice, under Needs you and under
     * Active, and Needs you comes first in the tree.
     */
    private fun tapWaiting(name: String) = compose.onAllNodesWithText(name)[0].performClick()

    /** More, then its "Recurring" row; waits for the screen to have read (its subtitle says how many are active). */
    private fun openRecurring(subtitle: String) {
        compose.openMore()
        tap("Recurring")
        awaitText(subtitle)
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

    private fun occurrenceOf(rule: RecurringRule) = blocking { kit.occurrenceRepository.forRule(rule.meta.id).single() }

    // --- getting there

    @Test
    fun `More lists Recurring with its words, and tapping it opens the screen`() {
        start()
        show()
        compose.openMore()

        compose.onNodeWithText("Rules and subscriptions").assertIsDisplayed()
        tap("Recurring")

        awaitText("No recurring rules yet")
        compose.onNodeWithText("0 active").assertIsDisplayed()
        compose.onNodeWithContentDescription("Add rule").assertIsDisplayed()
        // A pushed screen: the tab bar is hidden and Back returns to More.
        compose.tabCount() shouldBe 0
        compose.onNodeWithContentDescription("Back").performClick()
        awaitText("Categories")
        compose.tabCount() shouldBe TAB_ORDER.size
    }

    // --- Needs you: confirm

    @Test
    fun `a waiting rent shows under Needs you as overdue, and Confirm adds it as a verified recurring transaction`() {
        start()
        val rent = rule("Rent")
        catchUp()
        show()

        openRecurring("1 active")

        compose.onNodeWithText("Needs you").assertIsDisplayed()
        compose.onNodeWithText("Due Dec 1").assertIsDisplayed()
        compose.onNodeWithText("Overdue").assertIsDisplayed()
        // The rule is listed twice, under Needs you and under Active, each with its amount.
        compose.onAllNodesWithText("−₹25,000.00", useUnmergedTree = true).assertCountEquals(2)

        tapWaiting("Rent")
        awaitText("Confirm")
        compose.onNodeWithText("25,000.00").assertIsDisplayed()
        compose.onNodeWithContentDescription("Date, Dec 1, 2026").assertIsDisplayed()
        tap("Confirm")
        awaitGone("Due Dec 1")

        compose.onNodeWithText("Active").assertIsDisplayed()
        awaitGone("Needs you")
        val done = occurrenceOf(rent)
        done.state shouldBe OccurrenceState.CREATED
        val transaction = blocking { kit.transactionRepository.get(done.transactionId!!) }!!
        transaction.state shouldBe TxnState.VERIFIED
        transaction.source shouldBe TxnSource.RECURRING
        transaction.title shouldBe "Rent"

        // The Transactions tab lists it, and its detail names the source.
        compose.onNodeWithContentDescription("Back").performClick()
        awaitText("Categories")
        compose.tab("Transactions").performClick()
        // A transaction row speaks as one node, so it is found by its description.
        awaitMain {
            compose.waitForIdle()
            compose.onAllNodesWithContentDescription("Rent", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("Rent", substring = true).performClick()
        awaitMain {
            compose.waitForIdle()
            compose.onAllNodesWithText("From a recurring rule", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
    }

    // --- Needs you: skip

    @Test
    fun `Skip removes a waiting date, creates no transaction and leaves a skipped update in its audit trail`() {
        start()
        val rent = rule("Rent")
        val gym = rule("Gym", rupees = 500)
        catchUp()
        show()
        openRecurring("2 active")

        tapWaiting("Gym")
        awaitText("Skip")
        tap("Skip")
        awaitMain {
            compose.waitForIdle()
            compose.onAllNodesWithText("Gym").fetchSemanticsNodes().size == 1
        }

        // Only Gym's waiting row is gone; Rent still waits, and Gym is still listed under Active.
        compose.onNodeWithText("Due Dec 1").assertIsDisplayed()
        occurrenceOf(gym).state shouldBe OccurrenceState.SKIPPED
        occurrenceOf(rent).state shouldBe OccurrenceState.PENDING
        database.rowCount("ledger_transaction") shouldBe 0L
        blocking { kit.trailOf("recurring_occurrence", occurrenceOf(gym).meta.id.value) }.map { it.action } shouldBe
            listOf(AuditAction.CREATE, AuditAction.UPDATE)
    }

    // --- an EMI rule

    @Test
    fun `an EMI rule lists under Active with an EMI badge, and Confirm adds its EMI as a recurring transaction`() {
        start()
        val emi = emiRule()
        catchUp()
        show()
        openRecurring("1 active")

        // The Active row carries the badge; the Needs you row has its Overdue chip in the one slot.
        compose.onAllNodesWithText("EMI").assertCountEquals(1)
        tapWaiting(emi.name)
        awaitText("Confirm")
        tap("Confirm")
        awaitGone("Due Dec 1")

        val done = occurrenceOf(emi)
        done.state shouldBe OccurrenceState.CREATED
        blocking { kit.transactionRepository.get(done.transactionId!!) }!!.source shouldBe TxnSource.RECURRING
    }

    @Test
    fun `Skip works on a waiting EMI date and writes no transaction`() {
        start()
        val emi = emiRule()
        catchUp()
        show()
        openRecurring("1 active")

        tapWaiting(emi.name)
        awaitText("Skip")
        tap("Skip")
        awaitGone("Due Dec 1")

        occurrenceOf(emi).state shouldBe OccurrenceState.SKIPPED
        database.rowCount("ledger_transaction") shouldBe 0L
    }

    @Test
    fun `an EMI rule's detail offers no Delete, and its Edit opens the loan form`() {
        start()
        val emi = emiRule(start = LocalDate.of(2027, 1, 5))
        show()
        openRecurring("1 active")

        tap(emi.name)
        awaitText("Edit")
        compose.onAllNodesWithText("EMI").assertCountEquals(1)
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Cancel rule").assertIsDisplayed()
        has("Delete rule") shouldBe false
        compose.onNodeWithContentDescription("More options").performClick()
        tap("Edit")

        awaitMain {
            compose.waitForIdle()
            route() == Routes.LOAN_EDIT
        }
        navController!!
            .currentBackStackEntry!!
            .arguments!!
            .getString(Routes.ARG_ID) shouldBe emi.loanId!!.value
    }

    // --- Active, and paused

    @Test
    fun `an automatic subscription lists under Active with its badge, provider and schedule line`() {
        start()
        rule("Netflix", mode = RuleMode.AUTO, kind = RuleKind.SUBSCRIPTION, rupees = 649)
        catchUp()
        show()

        openRecurring("1 active")

        compose.onNodeWithText("Active").assertIsDisplayed()
        compose.onNodeWithText("Netflix").assertIsDisplayed()
        compose.onNodeWithText("Subscription").assertIsDisplayed()
        compose.onNodeWithText("Every month · next Jan 1, 2027 · adds automatically").assertIsDisplayed()
        has("Needs you") shouldBe false
    }

    @Test
    fun `a paused rule lists in the collapsed section with since when, and expands on a tap`() {
        start()
        rule("Netflix", mode = RuleMode.AUTO, kind = RuleKind.SUBSCRIPTION, rupees = 649)
        val broadband = rule("Broadband", rupees = 1_199, start = LocalDate.of(2027, 1, 1))
        blocking { kit.recurring.pause(broadband.meta.id, today) }
        catchUp()
        show()
        openRecurring("1 active")

        compose.onNodeWithText("Paused and cancelled (1)").assertIsDisplayed()
        has("Broadband") shouldBe false
        tap("Paused and cancelled (1)")

        awaitText("Broadband")
        compose.onNodeWithText("Paused since Dec 8").assertIsDisplayed()
    }

    // --- a date that could not be added

    @Test
    fun `a blocked automatic date opens a sheet with the reason and Edit rule instead of Confirm`() {
        start()
        rule("Netflix", mode = RuleMode.AUTO, kind = RuleKind.SUBSCRIPTION, rupees = 649)
        blocking { kit.accounts.archive(world.bank.meta.id) }
        catchUp()
        show()
        openRecurring("1 active")
        compose.onNodeWithText("Due Dec 1 · Couldn't add automatically").assertIsDisplayed()

        tapWaiting("Netflix")

        awaitText("Edit rule")
        compose.onNodeWithText("Couldn't add automatically: the account is archived").assertIsDisplayed()
        has("Confirm") shouldBe false
        compose.onNodeWithText("Skip").assertIsDisplayed()
        database.rowCount("ledger_transaction") shouldBe 0L
    }

    @Test
    fun `Edit rule on a blocked EMI date opens the loan form`() {
        start()
        val emi = emiRule(mode = RuleMode.AUTO)
        blocking { kit.accounts.archive(world.bank.meta.id) }
        catchUp()
        show()
        openRecurring("1 active")

        tapWaiting(emi.name)
        awaitText("Edit rule")
        tap("Edit rule")

        awaitMain {
            compose.waitForIdle()
            route() == Routes.LOAN_EDIT
        }
        navController!!
            .currentBackStackEntry!!
            .arguments!!
            .getString(Routes.ARG_ID) shouldBe emi.loanId!!.value
    }

    @Test
    fun `Edit rule on a blocked ordinary rule still opens the rule form`() {
        start()
        rule("Netflix", mode = RuleMode.AUTO, kind = RuleKind.SUBSCRIPTION, rupees = 649)
        blocking { kit.accounts.archive(world.bank.meta.id) }
        catchUp()
        show()
        openRecurring("1 active")

        tapWaiting("Netflix")
        awaitText("Edit rule")
        tap("Edit rule")

        awaitMain {
            compose.waitForIdle()
            route() == Routes.RECURRING_EDIT
        }
    }

    // --- a write that fails

    @Test
    fun `a failed confirm says so inside the sheet, keeps what was typed, logs only enums, and a retry works`() {
        start()
        val rent = rule("Rent")
        catchUp()
        val audit = FailsOnDemand(RoomAuditLog(database.auditDao()))
        show(audit)
        openRecurring("1 active")
        tapWaiting("Rent")
        awaitText("Confirm")
        ShadowLog.clear()
        audit.failure = IllegalStateException("boom: secret detail")

        tap("Confirm")

        awaitText("Couldn't add it. Try again.")
        // The sheet stays open with its fields and both buttons usable again; nothing was written.
        compose.onNodeWithText("25,000.00").assertIsDisplayed()
        compose.onNodeWithText("Confirm").assertIsEnabled()
        // ... and the message is in the sheet, above its buttons: a snackbar would sit behind the sheet.
        val message = compose.onNodeWithText("Couldn't add it. Try again.").fetchSemanticsNode().boundsInRoot
        val confirm = compose.onNodeWithText("Confirm").fetchSemanticsNode().boundsInRoot
        (message.bottom <= confirm.top) shouldBe true
        occurrenceOf(rent).state shouldBe OccurrenceState.PENDING
        database.rowCount("ledger_transaction") shouldBe 0L
        ShadowLog.getLogs().filter { it.tag == SafeLog.TAG }.map { it.msg } shouldBe
            listOf("entity_action_failed kind=RECURRING_RULE action=CONFIRM")

        audit.failure = null
        tap("Confirm")

        awaitGone("Couldn't add it. Try again.")
        awaitGone("Due Dec 1")
        occurrenceOf(rent).state shouldBe OccurrenceState.CREATED
        database.rowCount("ledger_transaction") shouldBe 1L
    }

    // --- the foreground trigger

    @Test
    fun `when the catch-up writes while the screen is open, the new waiting date appears without leaving it`() {
        start()
        show()
        openRecurring("0 active")
        rule("Rent")
        blocking { kit.recurringCatchUp.catchUp(today, zone) }
        database.awaitSettled()
        // Nothing has told the screen yet: it still shows what it read.
        has("Due Dec 1") shouldBe false

        runs.value += 1

        awaitText("Due Dec 1")
        compose.onNodeWithText("Overdue").assertIsDisplayed()
        compose.onNodeWithText("1 active").assertIsDisplayed()
    }
}
