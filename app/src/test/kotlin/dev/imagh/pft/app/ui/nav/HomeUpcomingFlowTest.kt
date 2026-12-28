package dev.imagh.pft.app.ui.nav

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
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
 * Home's Upcoming section end to end (slice E E4f, plan ED13-ED15): real in-memory Room, the real navigation host and
 * the real services, with rules seeded and caught up through the services (the foreground trigger is not attached; the
 * test calls `catchUp` itself and ticks the run counter, as ED14 says). It asserts what is on screen and what is
 * persisted, never that anything was called. "Today" is 8 Dec 2026 in Kolkata; dates read in the test locale (en-US).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h1400dp-xxhdpi")
class HomeUpcomingFlowTest {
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

    private fun rule(
        name: String,
        start: LocalDate = LocalDate.of(2026, 12, 1),
        rupees: Long = 25_000,
        frequency: Frequency = Frequency.MONTHLY,
        kind: RuleKind = RuleKind.RECURRING,
        mode: RuleMode = RuleMode.CONFIRM,
    ): RecurringRule =
        blocking {
            kit.recurring.create(
                RecurringRuleDraft(
                    name = name,
                    kind = kind,
                    type = TransactionType.EXPENSE,
                    amount = Paise(rupees * 100),
                    accountId = world.bank.meta.id,
                    toAccountId = null,
                    categoryId = world.groceries.meta.id,
                    tagIds = emptySet(),
                    schedule = RecurrenceSchedule(frequency, 1, start, null, null),
                    mode = mode,
                ),
                today,
            )
        }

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

    private fun tap(text: String) = compose.onNodeWithText(text).performClick()

    private fun top(text: String): Float =
        compose
            .onNodeWithText(text)
            .fetchSemanticsNode()
            .positionInRoot.y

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

    private fun occurrencesOf(rule: RecurringRule) = blocking { kit.occurrenceRepository.forRule(rule.meta.id) }

    /** Seeds the world (identity, accounts, categories) the rules refer to; before any rule. */
    private fun start() {
        blocking { world.start() }
    }

    // --- not there when there is nothing to show

    @Test
    fun `nothing waiting or due within a week draws no Upcoming section`() {
        start()
        rule("Insurance", start = LocalDate.of(2027, 1, 20))
        catchUp()
        show()

        compose.onNodeWithText("Recent transactions").assertIsDisplayed()
        has("Upcoming") shouldBe false
        has("Insurance") shouldBe false
    }

    // --- the rows and their order

    @Test
    fun `an overdue rent leads a Netflix due in three days, and a not yet due row has no chip`() {
        start()
        rule("Rent")
        rule("Netflix", start = LocalDate.of(2026, 12, 11), rupees = 649, kind = RuleKind.SUBSCRIPTION)
        catchUp()
        show()

        compose.onNodeWithText("Upcoming").assertIsDisplayed()
        compose.onNodeWithText("Overdue").assertIsDisplayed()
        compose.onNodeWithText("Due Dec 1").assertIsDisplayed()
        compose.onNodeWithText("Due Dec 11 · in 3 days").assertIsDisplayed()
        compose.onAllNodesWithText("Overdue").fetchSemanticsNodes().size shouldBe 1
        (top("Rent") < top("Netflix")) shouldBe true
        // The section sits between the quick actions and Recent transactions.
        (top("Budgets") < top("Upcoming")) shouldBe true
        (top("Upcoming") < top("Recent transactions")) shouldBe true
        // Two dates are all there is: the link says "See all" with no count.
        compose.onNodeWithText("See all").assertIsDisplayed()
        has("See all (2)") shouldBe false
    }

    // --- the confirm sheet

    @Test
    fun `tapping rent opens the sheet, and Confirm removes the row and puts the rent under Recent`() {
        start()
        val rent = rule("Rent")
        rule("Netflix", start = LocalDate.of(2026, 12, 11), rupees = 649)
        catchUp()
        show()

        tap("Rent")

        awaitText("Confirm")
        compose.onNodeWithText("25,000.00").assertIsDisplayed()
        tap("Confirm")
        awaitGone("Due Dec 1")

        // Netflix still waits; the rent is now a verified recurring transaction, listed under Recent.
        compose.onNodeWithText("Due Dec 11 · in 3 days").assertIsDisplayed()
        awaitMain {
            compose.waitForIdle()
            compose.onAllNodesWithContentDescription("Rent", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        val done = occurrencesOf(rent).single()
        done.state shouldBe OccurrenceState.CREATED
        val transaction = blocking { kit.transactionRepository.get(done.transactionId!!) }!!
        transaction.state shouldBe TxnState.VERIFIED
        transaction.source shouldBe TxnSource.RECURRING
        transaction.title shouldBe "Rent"
        database.rowCount("ledger_transaction") shouldBe 1L
    }

    @Test
    fun `Skip removes the row, adds no transaction and leaves the date skipped`() {
        start()
        val rent = rule("Rent")
        catchUp()
        show()

        tap("Rent")
        awaitText("Skip")
        tap("Skip")
        awaitGone("Due Dec 1")

        occurrencesOf(rent).single().state shouldBe OccurrenceState.SKIPPED
        database.rowCount("ledger_transaction") shouldBe 0L
        has("Upcoming") shouldBe false
    }

    @Test
    fun `a failed Confirm says so inside the sheet, keeps what was typed, logs only enums, and a retry works`() {
        start()
        val rent = rule("Rent")
        catchUp()
        val audit = FailsOnDemand(RoomAuditLog(database.auditDao()))
        show(audit)
        tap("Rent")
        awaitText("Confirm")
        ShadowLog.clear()
        audit.failure = IllegalStateException("boom: secret detail")

        tap("Confirm")

        awaitText("Couldn't add it. Try again.")
        compose.onNodeWithText("25,000.00").assertIsDisplayed()
        compose.onNodeWithText("Confirm").assertIsEnabled()
        // The message is in the sheet, above its buttons: a snackbar would sit behind the sheet.
        val message = compose.onNodeWithText("Couldn't add it. Try again.").fetchSemanticsNode().boundsInRoot
        val confirm = compose.onNodeWithText("Confirm").fetchSemanticsNode().boundsInRoot
        (message.bottom <= confirm.top) shouldBe true
        occurrencesOf(rent).single().state shouldBe OccurrenceState.PENDING
        database.rowCount("ledger_transaction") shouldBe 0L
        ShadowLog.getLogs().filter { it.tag == SafeLog.TAG }.map { it.msg } shouldBe
            listOf("entity_action_failed kind=RECURRING_RULE action=CONFIRM")

        audit.failure = null
        tap("Confirm")

        awaitGone("Couldn't add it. Try again.")
        awaitGone("Due Dec 1")
        occurrencesOf(rent).single().state shouldBe OccurrenceState.CREATED
        database.rowCount("ledger_transaction") shouldBe 1L
    }

    @Test
    fun `a blocked automatic date opens the sheet with Edit rule, which closes it and opens the rule form`() {
        start()
        rule("Netflix", mode = RuleMode.AUTO, kind = RuleKind.SUBSCRIPTION, rupees = 649)
        blocking { kit.accounts.archive(world.bank.meta.id) }
        catchUp()
        show()
        compose.onNodeWithText("Due Dec 1 · Couldn't add automatically").assertIsDisplayed()

        tap("Netflix")

        awaitText("Edit rule")
        compose.onNodeWithText("Couldn't add automatically: the account is archived").assertIsDisplayed()
        has("Confirm") shouldBe false
        tap("Edit rule")

        // The pushed form is up (its title is "Edit rule" too), over a hidden tab bar.
        awaitMain {
            compose.waitForIdle()
            compose.tabCount() == 0
        }
        has("Edit rule") shouldBe true
        database.rowCount("ledger_transaction") shouldBe 0L

        // Back from the form: Home is as it was, and the sheet is not still open behind it.
        compose.onNodeWithContentDescription("Back").performClick()
        compose.awaitHomeLoaded()
        compose.onNodeWithText("Upcoming").assertIsDisplayed()
        has("Skip") shouldBe false
        has("Edit rule") shouldBe false
    }

    @Test
    fun `Edit rule on a blocked EMI date opens the loan form`() {
        start()
        val emi =
            blocking {
                kit.categories.seedDefaults()
                val loan =
                    kit.loanSchedules.create(
                        LoanDraft(
                            lender = "HDFC Bank",
                            emiAmount = Paise(2_500_000),
                            firstEmiDate = LocalDate.of(2026, 12, 1),
                            tenureMonths = 240,
                        ),
                        EmiSchedule(world.bank.meta.id, RuleMode.AUTO),
                        convertedPurchase = null,
                        today = today,
                    )
                checkNotNull(kit.loanSchedules.scheduleOf(loan.meta.id))
            }
        blocking { kit.accounts.archive(world.bank.meta.id) }
        catchUp()
        show()

        tap(emi.name)
        awaitText("Edit rule")
        tap("Edit rule")

        awaitMain {
            compose.waitForIdle()
            navController!!.currentDestination?.route == Routes.LOAN_EDIT
        }
        navController!!
            .currentBackStackEntry!!
            .arguments!!
            .getString(Routes.ARG_ID) shouldBe emi.loanId!!.value
    }

    // --- See all

    @Test
    fun `See all opens the Recurring screen, and Back returns to Home with the section`() {
        start()
        rule("Rent")
        catchUp()
        show()

        tap("See all")

        awaitText("1 active")
        compose.tabCount() shouldBe 0
        compose.onNodeWithContentDescription("Back").performClick()
        compose.awaitHomeLoaded()
        compose.onNodeWithText("Upcoming").assertIsDisplayed()
        compose.tabCount() shouldBe TAB_ORDER.size
    }

    @Test
    fun `four waiting dates show three rows, oldest first, and See all with the count`() {
        start()
        rule("Rent", start = LocalDate.of(2026, 12, 1))
        rule("Gym", start = LocalDate.of(2026, 12, 2), rupees = 500)
        rule("Internet", start = LocalDate.of(2026, 12, 3), rupees = 1_199)
        rule("Water", start = LocalDate.of(2026, 12, 4), rupees = 300)
        catchUp()
        show()

        compose.onNodeWithText("See all (4)").assertIsDisplayed()
        has("Rent") shouldBe true
        has("Gym") shouldBe true
        has("Internet") shouldBe true
        has("Water") shouldBe false
        (top("Rent") < top("Gym") && top("Gym") < top("Internet")) shouldBe true
        has("See all") shouldBe false
    }

    // --- the foreground trigger

    @Test
    fun `when the catch-up writes while Home is open, the new row appears without leaving it`() {
        start()
        show()
        rule("Rent")
        catchUp()
        database.awaitSettled()
        // Nothing has told Home yet: it still shows what it read.
        has("Upcoming") shouldBe false

        runs.value += 1

        awaitText("Upcoming")
        compose.onNodeWithText("Due Dec 1").assertIsDisplayed()
        compose.onNodeWithText("Overdue").assertIsDisplayed()
    }

    // --- a rule with several listed dates (the owner's open question, plan ED13 / core `home`)

    @Test
    fun `a daily rule lists its next dates, and Confirm on its next date adds that one`() {
        start()
        val daily = rule("Pill", start = LocalDate.of(2026, 12, 9), rupees = 50, frequency = Frequency.DAILY)
        catchUp()
        show()
        compose.onNodeWithText("Due Dec 9 · in 1 day").assertIsDisplayed()
        compose.onNodeWithText("Due Dec 10 · in 2 days").assertIsDisplayed()
        compose.onAllNodesWithText("Pill").fetchSemanticsNodes().size shouldBe 3

        compose.onAllNodesWithText("Pill")[0].performClick()
        awaitText("Confirm")
        tap("Confirm")
        awaitGone("Due Dec 9 · in 1 day")

        occurrencesOf(daily).map { it.dueDate to it.state } shouldBe
            listOf(LocalDate.of(2026, 12, 9) to OccurrenceState.CREATED)
        database.rowCount("ledger_transaction") shouldBe 1L
    }

    /**
     * Records what the user sees today (reported to the owner, not designed): the second row of a daily rule is a date
     * that is neither waiting, today nor the rule's next date, so core refuses it as stale. The sheet opens, Confirm
     * closes it with no message, the row stays and nothing is written.
     */
    @Test
    fun `Confirm on a later date of the same rule closes the sheet silently and writes nothing`() {
        start()
        val daily = rule("Pill", start = LocalDate.of(2026, 12, 9), rupees = 50, frequency = Frequency.DAILY)
        catchUp()
        show()

        compose.onAllNodesWithText("Pill")[1].performClick()
        awaitText("Confirm")
        tap("Confirm")
        awaitGone("Confirm")
        database.awaitSettled()

        compose.onNodeWithText("Due Dec 10 · in 2 days").assertIsDisplayed()
        compose.onAllNodesWithText("Pill").fetchSemanticsNodes().size shouldBe 3
        has("Couldn't add it. Try again.") shouldBe false
        occurrencesOf(daily).size shouldBe 0
        database.rowCount("ledger_transaction") shouldBe 0L
    }
}
