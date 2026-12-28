package dev.imagh.pft.app.ui.nav

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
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
import dev.imagh.pft.app.testing.closeWhenIdle
import dev.imagh.pft.app.testing.testAppLock
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.ledger.audit.AuditEntry
import dev.imagh.pft.ledger.audit.AuditLog
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.ConfirmAdjust
import dev.imagh.pft.recurring.OccurrenceState
import dev.imagh.pft.recurring.RecurringRule
import dev.imagh.pft.recurring.RecurringRuleDraft
import dev.imagh.pft.recurring.RuleKind
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.RuleStatus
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
 * The recurring rule detail and its actions end to end (slice E E4d, plan ED10, ED11, ED18): real in-memory Room, the
 * real navigation host and the real services, opened from the Recurring screen. Rules are seeded and caught up through
 * the services (the foreground trigger is not attached; the test calls `catchUp` itself, as ED14 says). It asserts what
 * is on screen and what is persisted, never that anything was called. "Today" starts as 8 Dec 2026 in Kolkata and a
 * test can move the clock. Dates read in the test locale (en-US): "Jan 1, 2027" next year, "Dec 1" this year.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h1400dp-xxhdpi")
class RecurringDetailFlowTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val database: PftDatabase = TestDatabase.create()
    private val kit = RoomTestKit(database)
    private val world = QueryWorld(kit)
    private val zone = RoomTestKit.ZONE
    private val today = LocalDate.of(2026, 12, 8)

    /** The clock every read asks for; a test moves it to cross days and months. */
    private var now: Clock = Clock.fixed(Instant.parse("2026-12-08T04:30:00Z"), zone)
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
        start: LocalDate = LocalDate.of(2027, 1, 1),
    ): RecurringRule =
        blocking {
            kit.recurring.create(
                RecurringRuleDraft(
                    name = name,
                    kind = kind,
                    type = TransactionType.EXPENSE,
                    amount = Paise(2_500_000),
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

    private fun catchUp(on: LocalDate = today) = blocking { kit.recurringCatchUp.catchUp(on, zone) }

    private fun show(auditLog: AuditLog = RoomAuditLog(database.auditDao())) {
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

    /** More, its "Recurring" row, and waits for the list to have read (its subtitle says how many are active). */
    private fun openRecurring(subtitle: String) {
        compose.openMore()
        tap("Recurring")
        awaitText(subtitle)
    }

    /** From the list, taps the Active row that says [schedule] and waits for the detail's facts. */
    private fun openDetail(schedule: String) {
        tap(schedule)
        awaitText("Repeats")
    }

    private fun confirm(
        rule: RecurringRule,
        due: LocalDate,
    ) = blocking { kit.recurringCatchUp.confirm(rule.meta.id, due, ConfirmAdjust(), today, zone) }

    private fun stored(rule: RecurringRule) = blocking { kit.recurring.get(rule.meta.id) }

    private fun occurrences(rule: RecurringRule) = blocking { kit.occurrenceRepository.forRule(rule.meta.id) }

    private fun moveTo(date: LocalDate) {
        now = Clock.fixed(date.atTime(12, 0).atZone(zone).toInstant(), zone)
    }

    // --- the detail

    @Test
    fun `tapping an Active row opens the detail with its title, schedule, amount and facts`() {
        start()
        val rent = rule("Rent")
        show()
        openRecurring("1 active")

        openDetail("Every month · next Jan 1, 2027 · asks you")

        // A pushed screen with its own Back, and no tab bar.
        compose.tabCount() shouldBe 0
        compose.onNodeWithContentDescription("Back").assertIsDisplayed()
        compose.onNodeWithText("Every month · next Jan 1, 2027").assertIsDisplayed()
        compose.onNodeWithText("Rent").assertIsDisplayed()
        // The hero is the rule's amount as an expense, once.
        compose.onAllNodesWithText("−₹25,000.00", useUnmergedTree = true).fetchSemanticsNodes().size shouldBe 1
        compose.onNodeWithText("Active").assertIsDisplayed()
        val facts =
            listOf(
                "Repeats" to "Every month",
                "First due" to "Jan 1, 2027",
                "Ends" to "Never",
                "When due" to "Ask me first",
                "Account" to "HDFC",
                "Category" to "Groceries",
            )
        facts.forEach { (label, value) ->
            compose.onNodeWithText(label, useUnmergedTree = true).assertIsDisplayed()
            compose.onNodeWithText(value, useUnmergedTree = true).assertIsDisplayed()
        }
        compose.onNodeWithText("Next due Jan 1, 2027").assertIsDisplayed()
        // Reading it wrote nothing.
        stored(rent)!!.status shouldBe RuleStatus.ACTIVE
        occurrences(rent).size shouldBe 0
    }

    @Test
    fun `the Dates section lists added, skipped and waiting dates, and the next date with Confirm early`() {
        start()
        val rent = rule("Rent", start = LocalDate.of(2026, 9, 1))
        catchUp()
        confirm(rent, LocalDate.of(2026, 9, 1))
        blocking { kit.recurringCatchUp.skip(rent.meta.id, LocalDate.of(2026, 10, 1), today) }
        show()
        openRecurring("1 active")

        openDetail("Every month · next Jan 1, 2027 · asks you")

        compose.onNodeWithText("Dates").assertIsDisplayed()
        compose.onNodeWithText("Next due Jan 1, 2027").assertIsDisplayed()
        compose.onNodeWithText("Confirm early").assertIsDisplayed()
        listOf("Dec 1 · Waiting", "Nov 1 · Waiting", "Oct 1 · Skipped", "Sep 1 · Added").forEach {
            compose.onNodeWithText(it).assertIsDisplayed()
        }
    }

    @Test
    fun `an added date opens its transaction and Back returns to the rule`() {
        start()
        val rent = rule("Rent", start = LocalDate.of(2026, 12, 1))
        catchUp()
        confirm(rent, LocalDate.of(2026, 12, 1))
        show()
        openRecurring("1 active")
        openDetail("Every month · next Jan 1, 2027 · asks you")

        tap("Dec 1 · Added")

        awaitMain {
            compose.waitForIdle()
            compose.onAllNodesWithText("From a recurring rule", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("Back").performClick()
        awaitText("Dec 1 · Added")
        route() shouldBe Routes.RECURRING_DETAIL
    }

    @Test
    fun `a waiting date opens the sheet, and Confirm adds it as a transaction`() {
        start()
        val rent = rule("Rent", start = LocalDate.of(2026, 12, 1))
        catchUp()
        show()
        openRecurring("1 active")
        openDetail("Every month · next Jan 1, 2027 · asks you")

        tap("Dec 1 · Waiting")

        awaitText("Confirm")
        compose.onNodeWithText("Due Dec 1").assertIsDisplayed()
        tap("Confirm")
        awaitText("Dec 1 · Added")
        occurrences(rent).single { it.dueDate == LocalDate.of(2026, 12, 1) }.state shouldBe OccurrenceState.CREATED
        database.rowCount("ledger_transaction") shouldBe 1L
    }

    @Test
    fun `Confirm early adds the next date, and the next date moves on`() {
        start()
        val rent = rule("Rent")
        show()
        openRecurring("1 active")
        openDetail("Every month · next Jan 1, 2027 · asks you")

        tap("Confirm early")

        awaitText("Due Jan 1, 2027")
        tap("Confirm")
        awaitText("Jan 1, 2027 · Added")
        compose.onNodeWithText("Next due Feb 1, 2027").assertIsDisplayed()
        occurrences(rent).single().state shouldBe OccurrenceState.CREATED
        database.rowCount("ledger_transaction") shouldBe 1L
    }

    @Test
    fun `Skip on the next date skips it without a transaction, and the next date moves on`() {
        start()
        val rent = rule("Rent")
        show()
        openRecurring("1 active")
        openDetail("Every month · next Jan 1, 2027 · asks you")

        // The next date's own Skip (the sheet's is not open yet).
        tap("Skip")
        awaitText("Due Jan 1, 2027")
        // Two Skip buttons now: the row's, and the sheet's (the sheet is a window of its own, its node comes last).
        compose.onAllNodesWithText("Skip").fetchSemanticsNodes().size shouldBe 2
        compose.onAllNodesWithText("Skip")[1].performClick()
        awaitText("Jan 1, 2027 · Skipped")

        compose.onNodeWithText("Next due Feb 1, 2027").assertIsDisplayed()
        occurrences(rent).single().state shouldBe OccurrenceState.SKIPPED
        database.rowCount("ledger_transaction") shouldBe 0L
    }

    @Test
    fun `the next date's buttons and the bar's buttons are at least 48dp tall`() {
        start()
        rule("Rent")
        show()
        openRecurring("1 active")
        openDetail("Every month · next Jan 1, 2027 · asks you")

        listOf("Confirm early", "Skip", "Pause", "Edit").forEach {
            compose.onNodeWithText(it).assertHeightIsAtLeast(48.dp)
        }
        // An icon button draws 40dp but its touch target is 48dp (digest: assert the touch bounds).
        val touch = compose.onNodeWithContentDescription("More options").fetchSemanticsNode().touchBoundsInRoot
        (touch.height >= with(compose.density) { 48.dp.toPx() }) shouldBe true
    }

    // --- pause, resume, cancel

    @Test
    fun `Pause says since when, and a later catch-up adds nothing while paused`() {
        start()
        val netflix =
            rule("Netflix", mode = RuleMode.AUTO, kind = RuleKind.SUBSCRIPTION, start = LocalDate.of(2026, 12, 1))
        catchUp()
        database.rowCount("ledger_transaction") shouldBe 1L
        show()
        openRecurring("1 active")
        openDetail("Every month · next Jan 1, 2027 · adds automatically")

        tap("Pause")

        awaitText("Paused since Dec 8")
        compose.onNodeWithText("Paused").assertIsDisplayed()
        compose.onNodeWithText("Resume").assertIsEnabled()
        has("Pause") shouldBe false
        stored(netflix)!!.status shouldBe RuleStatus.PAUSED

        moveTo(LocalDate.of(2027, 2, 15))
        catchUp(LocalDate.of(2027, 2, 15))

        database.rowCount("ledger_transaction") shouldBe 1L
        occurrences(netflix).size shouldBe 1
    }

    @Test
    fun `Resume after two months records the two dates inside the pause as skipped`() {
        start()
        val netflix =
            rule("Netflix", mode = RuleMode.AUTO, kind = RuleKind.SUBSCRIPTION, start = LocalDate.of(2026, 12, 1))
        catchUp()
        show()
        openRecurring("1 active")
        openDetail("Every month · next Jan 1, 2027 · adds automatically")
        tap("Pause")
        awaitText("Paused since Dec 8")
        moveTo(LocalDate.of(2027, 2, 15))

        tap("Resume")

        awaitText("Jan 1 · Skipped")
        compose.onNodeWithText("Feb 1 · Skipped").assertIsDisplayed()
        stored(netflix)!!.status shouldBe RuleStatus.ACTIVE
        occurrences(netflix).map { it.dueDate to it.state }.toSet() shouldBe
            setOf(
                LocalDate.of(2026, 12, 1) to OccurrenceState.CREATED,
                LocalDate.of(2027, 1, 1) to OccurrenceState.SKIPPED,
                LocalDate.of(2027, 2, 1) to OccurrenceState.SKIPPED,
            )
        database.rowCount("ledger_transaction") shouldBe 1L
    }

    @Test
    fun `Cancel stops the rule, the detail says since when, and the list files it under paused and cancelled`() {
        start()
        val rent = rule("Rent")
        show()
        openRecurring("1 active")
        openDetail("Every month · next Jan 1, 2027 · asks you")

        compose.onNodeWithContentDescription("More options").performClick()
        tap("Cancel rule")

        awaitText("Stopped since Dec 8")
        compose.onNodeWithText("Cancelled").assertIsDisplayed()
        compose.onNodeWithText("Resume").assertIsDisplayed()
        stored(rent)!!.status shouldBe RuleStatus.CANCELLED
        compose.onNodeWithContentDescription("Back").performClick()
        awaitText("Paused and cancelled (1)")
        compose.onNodeWithText("0 active").assertIsDisplayed()
        tap("Paused and cancelled (1)")
        awaitText("Rent")
    }

    // --- delete

    @Test
    fun `Delete goes back to the list with Undo, and Undo brings the rule back`() {
        start()
        val rent = rule("Rent")
        show()
        openRecurring("1 active")
        openDetail("Every month · next Jan 1, 2027 · asks you")

        compose.onNodeWithContentDescription("More options").performClick()
        tap("Delete rule")

        awaitText("Rule deleted")
        awaitRoute(Routes.RECURRING)
        awaitText("No recurring rules yet")
        stored(rent) shouldBe null
        tap("Undo")
        awaitText("1 active")
        stored(rent)!!.meta.id shouldBe rent.meta.id
        occurrences(rent).size shouldBe 0
    }

    @Test
    fun `an expired Undo is not offered again when the list is shown again`() {
        start()
        val rent = rule("Rent")
        rule("Gym")
        show()
        openRecurring("2 active")
        tap("Rent")
        awaitText("Repeats")
        compose.onNodeWithContentDescription("More options").performClick()
        tap("Delete rule")
        awaitText("Rule deleted")
        awaitText("1 active")
        stored(rent) shouldBe null

        // Leave the list for another rule's detail and come back: the delete stands and Undo is gone.
        tap("Gym")
        awaitText("Repeats")
        compose.onNodeWithContentDescription("Back").performClick()
        awaitText("1 active")
        awaitText("Gym")

        has("Rule deleted") shouldBe false
        stored(rent) shouldBe null
    }

    // --- references that became unusable

    @Test
    fun `with its account archived the detail says what to fix, and Edit fixes it`() {
        start()
        val rent = rule("Rent")
        blocking { kit.accounts.archive(world.bank.meta.id) }
        show()
        openRecurring("1 active")

        openDetail("Every month · next Jan 1, 2027 · asks you")

        compose.onNodeWithText("Needs attention: account archived").assertIsDisplayed()
        tap("Edit")
        awaitText("When due")
        tapField("Account, HDFC")
        awaitText("Choose account")
        tap("SBI")
        awaitGone("Choose account")
        compose.onNodeWithText("Save").performClick()

        awaitRoute(Routes.RECURRING_DETAIL)
        awaitGone("Needs attention: account archived")
        compose.onNodeWithText("SBI", useUnmergedTree = true).assertIsDisplayed()
        stored(rent)!!.accountId shouldBe world.savings.meta.id
    }

    @Test
    fun `Edit rule on a blocked date closes the sheet, and it is not there when the form returns`() {
        start()
        val netflix =
            rule("Netflix", mode = RuleMode.AUTO, kind = RuleKind.SUBSCRIPTION, start = LocalDate.of(2026, 12, 1))
        blocking { kit.accounts.archive(world.bank.meta.id) }
        catchUp()
        show()
        openRecurring("1 active")
        openDetail("Every month · next Jan 1, 2027 · adds automatically")
        tap("Dec 1 · Waiting")
        awaitText("Couldn't add automatically: the account is archived")

        tap("Edit rule")
        awaitText("When due")
        compose.onNodeWithContentDescription("Back").performClick()

        awaitRoute(Routes.RECURRING_DETAIL)
        awaitText("Dec 1 · Waiting")
        has("Edit rule") shouldBe false
        occurrences(netflix).single().state shouldBe OccurrenceState.PENDING
    }

    // --- a rule that is not there

    @Test
    fun `a route id that does not exist pops back with a fixed notice`() {
        start()
        show()
        openRecurring("0 active")

        compose.runOnUiThread { navController!!.navigate(Routes.recurringDetail("no such rule")) }

        awaitText("That rule no longer exists")
        route() shouldBe Routes.RECURRING
        compose.onNodeWithText("0 active").assertIsDisplayed()
    }

    @Test
    fun `a rule deleted while its detail is open pops back with the notice on the next resume`() {
        start()
        val rent = rule("Rent")
        show()
        openRecurring("1 active")
        openDetail("Every month · next Jan 1, 2027 · asks you")
        // Deleted from elsewhere: opening the form (which finds no rule and pops) and returning resumes the detail.
        blocking { kit.recurring.delete(rent.meta.id) }
        tap("Edit")

        awaitText("That rule no longer exists")
        route() shouldBe Routes.RECURRING
    }

    // --- a write that fails

    @Test
    fun `a failed Pause says so in a snackbar, changes nothing, logs only enums, and a retry works`() {
        start()
        val rent = rule("Rent")
        val audit = FailsOnDemand(RoomAuditLog(database.auditDao()))
        show(audit)
        openRecurring("1 active")
        openDetail("Every month · next Jan 1, 2027 · asks you")
        ShadowLog.clear()
        audit.failure = IllegalStateException("boom: secret detail")

        tap("Pause")

        awaitText("Couldn't pause it. Try again.")
        stored(rent)!!.status shouldBe RuleStatus.ACTIVE
        compose.onNodeWithText("Pause").assertIsEnabled()
        ShadowLog.getLogs().filter { it.tag == SafeLog.TAG }.map { it.msg } shouldBe
            listOf("entity_action_failed kind=RECURRING_RULE action=PAUSE")

        audit.failure = null
        tap("Pause")

        awaitText("Paused since Dec 8")
        stored(rent)!!.status shouldBe RuleStatus.PAUSED
    }

    private fun tapField(description: String) = compose.onNodeWithContentDescription(description).performClick()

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
}
