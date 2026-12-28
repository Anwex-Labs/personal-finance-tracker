package dev.imagh.pft.app.ui.nav

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.navigation.compose.rememberNavController
import dev.imagh.pft.app.data.PftDatabase
import dev.imagh.pft.app.data.QueryWorld
import dev.imagh.pft.app.data.audit.RoomAuditLog
import dev.imagh.pft.app.data.common.EpochMillis
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.app.testing.closeWhenIdle
import dev.imagh.pft.app.testing.testAppLock
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.recurring.RecurringHistoryFixtures
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.ConfirmAdjust
import dev.imagh.pft.recurring.RecurringRule
import dev.imagh.pft.recurring.RecurringRuleDraft
import dev.imagh.pft.recurring.RecurringRuleEdit
import dev.imagh.pft.recurring.RuleKind
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.schedule.Frequency
import dev.imagh.pft.recurring.schedule.RecurrenceSchedule
import io.kotest.matchers.comparables.shouldBeLessThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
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
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * The History section of the recurring rule detail end to end (slice E E4e, plan ED18): real in-memory Room, the real
 * navigation host and the real services. A rule is created, edited and caught up through the services (their clock is
 * the test clock, which a test advances so the rows have distinct times), and paused and resumed through the detail's
 * own buttons (which write on the UI clock, `now`). What the detail shows is read from the audit trail. "Today"
 * starts as 8 Dec 2026 in Kolkata. Dates read in the test locale (en-US): "Dec 1".
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h1400dp-xxhdpi")
class RecurringHistoryFlowTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val database: PftDatabase = TestDatabase.create()
    private val kit = RoomTestKit(database)
    private val world = QueryWorld(kit)
    private val zone = RoomTestKit.ZONE
    private val today = LocalDate.of(2026, 12, 8)
    private var now: Clock = Clock.fixed(Instant.parse("2026-12-08T04:30:00Z"), zone)

    /**
     * The clock the UI's services write on: [now], moving on a millisecond at each reading so rows written at one
     * moment keep their order. A resume is read against the day its row was written, so the rows must carry the same
     * day the detail passes to the resume, as they do in the app.
     */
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

    private fun nextDay() = kit.clock.advance(Duration.ofDays(1))

    private fun rule(
        name: String,
        mode: RuleMode,
        start: LocalDate,
        kind: RuleKind = RuleKind.RECURRING,
    ): RecurringRule =
        blocking {
            kit.recurring.create(
                RecurringRuleDraft(
                    name = name,
                    kind = kind,
                    type = TransactionType.EXPENSE,
                    amount = Paise(64_900),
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

    private fun show() {
        compose.setContent {
            val controller = rememberNavController()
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
        awaitMain {
            compose.waitForIdle()
            compose.tabCount() == TAB_ORDER.size
        }
    }

    private fun awaitText(text: String) =
        awaitMain {
            compose.waitForIdle()
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }

    private fun tap(text: String) = compose.onNodeWithText(text).performClick()

    /** From Home to the list to the rule's detail, whose facts say "Repeats". */
    private fun openDetail(listLine: String) {
        compose.openMore()
        tap("Recurring")
        awaitText("1 active")
        tap(listLine)
        awaitText("Repeats")
    }

    private fun entry(title: String) = hasContentDescription("$title, ", substring = true)

    private fun awaitEntry(title: String) =
        awaitMain {
            compose.waitForIdle()
            compose.onAllNodes(entry(title)).fetchSemanticsNodes().isNotEmpty()
        }

    private fun entries(title: String) = compose.onAllNodes(entry(title))

    private fun top(title: String) =
        compose
            .onNode(entry(title))
            .fetchSemanticsNode()
            .positionInRoot.y

    private fun spoken(title: String): String =
        compose
            .onNode(entry(title))
            .fetchSemanticsNode()
            .config
            .getOrNull(SemanticsProperties.ContentDescription)
            .orEmpty()
            .joinToString()

    /** Every history entry on screen: each has the byline, which is spoken as part of its one description. */
    private fun allEntries() = compose.onAllNodes(hasContentDescription("by Akash on Pixel", substring = true))

    @Test
    fun `after an edit, a pause and a resume the History lists them newest first, skipped dates folded`() {
        blocking { world.start() }
        val netflix = rule("Netflix", RuleMode.AUTO, LocalDate.of(2026, 12, 1), RuleKind.SUBSCRIPTION)
        nextDay()
        blocking { kit.recurringCatchUp.catchUp(today, zone) }
        nextDay()
        blocking {
            kit.recurring.edit(
                netflix.meta.id,
                RecurringRuleEdit(
                    name = "Netflix",
                    amount = Paise(69_900),
                    accountId = world.bank.meta.id,
                    toAccountId = null,
                    categoryId = world.groceries.meta.id,
                    tagIds = emptySet(),
                    endDate = null,
                    maxCount = null,
                    mode = RuleMode.AUTO,
                ),
            )
        }
        show()
        openDetail("Every month · next Jan 1, 2027 · adds automatically")
        awaitText("History")
        awaitEntry("Edited")

        tap("Pause")
        awaitEntry("Paused")
        now =
            Clock.fixed(
                LocalDate
                    .of(2027, 2, 15)
                    .atTime(12, 0)
                    .atZone(zone)
                    .toInstant(),
                zone,
            )
        tap("Resume")
        awaitEntry("Resumed · 2 dates skipped")

        // The edit names both amounts; the creation names what the rule was created with; the date reads as one line.
        entries("Edited").assertCountEquals(1)
        spoken("Edited") shouldContainText "Amount ₹649.00 → ₹699.00"
        spoken("Created") shouldContainText "Name Netflix"
        spoken("Created") shouldContainText "Amount ₹649.00"
        spoken("Created") shouldContainText "Account HDFC"
        spoken("Created") shouldContainText "Category Groceries"
        entries("Dec 1: added automatically").assertCountEquals(1)
        // The two skipped dates are part of the resume's entry, not entries of their own.
        entries("Jan 1: skipped").assertCountEquals(0)
        entries("Feb 1: skipped").assertCountEquals(0)
        allEntries().assertCountEquals(5)
        // Newest first.
        val order =
            listOf("Resumed · 2 dates skipped", "Paused", "Edited", "Dec 1: added automatically", "Created")
        order.zipWithNext().forEach { (newer, older) -> top(newer) shouldBeLessThan top(older) }
    }

    @Test
    fun `a confirmed, a skipped and a waiting date each read as one line`() {
        blocking { world.start() }
        val rent = rule("Rent", RuleMode.CONFIRM, LocalDate.of(2026, 9, 1))
        nextDay()
        blocking { kit.recurringCatchUp.catchUp(today, zone) }
        nextDay()
        blocking { kit.recurringCatchUp.confirm(rent.meta.id, LocalDate.of(2026, 9, 1), ConfirmAdjust(), today, zone) }
        nextDay()
        blocking { kit.recurringCatchUp.skip(rent.meta.id, LocalDate.of(2026, 10, 1), today) }
        show()

        openDetail("Every month · next Jan 1, 2027 · asks you")

        awaitEntry("Sep 1: you confirmed")
        entries("Oct 1: skipped").assertCountEquals(1)
        entries("Nov 1: waiting for you").assertCountEquals(1)
        entries("Dec 1: waiting for you").assertCountEquals(1)
        // Each date's first row is its own "waiting for you" line, so September and October have one more.
        entries("Sep 1: waiting for you").assertCountEquals(1)
        entries("Oct 1: waiting for you").assertCountEquals(1)
    }

    @Test
    fun `a rule that was deleted and brought back still shows its whole history`() {
        blocking { world.start() }
        val rent = rule("Rent", RuleMode.CONFIRM, LocalDate.of(2027, 1, 1))
        nextDay()
        blocking { kit.recurring.delete(rent.meta.id) }
        nextDay()
        blocking { kit.recurring.restore(rent.meta.id) }
        show()

        openDetail("Every month · next Jan 1, 2027 · asks you")

        awaitEntry("Restored")
        entries("Deleted").assertCountEquals(1)
        entries("Created").assertCountEquals(1)
        top("Restored") shouldBeLessThan top("Deleted")
        top("Deleted") shouldBeLessThan top("Created")
    }

    @Test
    fun `values that cannot be read show as unknown, never as the raw id or word`() {
        blocking { world.start() }
        val rent = rule("Rent", RuleMode.CONFIRM, LocalDate.of(2027, 1, 1))
        val me = blocking { kit.identity.currentIdentity()!! }
        blocking {
            RoomAuditLog(database.auditDao()).append(
                RecurringHistoryFixtures
                    .rule(
                        "e-bad",
                        "2026-12-07T06:00:00Z",
                        AuditAction.UPDATE,
                        "amount" to ("64900" to "not-a-number"),
                        "account_id" to ("a-gone" to "a-gone-too"),
                        "category_id" to ("c-gone" to null),
                        "status" to ("ACTIVE" to "ODD-STATUS"),
                        user = me.user.id,
                        device = me.device.id,
                    ).let { it.copy(entityId = rent.meta.id.value) },
            )
        }
        show()

        openDetail("Every month · next Jan 1, 2027 · asks you")

        awaitEntry("Edited")
        val edited = spoken("Edited")
        edited shouldContainText "Status unknown"
        edited shouldContainText "Amount ₹649.00 → unknown"
        edited shouldContainText "Account unknown → unknown"
        edited shouldContainText "Category unknown → none"
        listOf("a-gone", "c-gone", "not-a-number", "ODD-STATUS").forEach { edited shouldNotContain it }
    }

    private infix fun String.shouldContainText(expected: String) {
        (expected in this) shouldBe true
    }
}
