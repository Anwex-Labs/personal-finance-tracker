package dev.imagh.pft.app.ui.nav

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasContentDescription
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
import dev.imagh.pft.app.testing.closeWhenIdle
import dev.imagh.pft.app.testing.testAppLock
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.ledger.loan.Loan
import dev.imagh.pft.ledger.loan.LoanDraft
import dev.imagh.pft.ledger.loan.LoanEdit
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.loan.EmiSchedule
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.comparables.shouldBeLessThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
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
import org.robolectric.shadows.ShadowLog
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * The History section of the loan detail end to end (slice F6d, plan FD14): real in-memory Room, the real navigation
 * host and the real loan services. A loan is created, edited, closed, reopened, deleted and restored through
 * `LoanScheduleService` (its clock is the test clock, which a test advances so the rows have distinct times) or
 * through the detail's own overflow (which writes on the UI clock, `now`), and what the detail shows is read from the
 * stored audit rows, never hand-inserted ones. "Today" is 8 Dec 2026 in Kolkata. Amounts read in the test locale
 * (en-US, Indian grouping, two decimals).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h2400dp-xxhdpi")
class LoanHistoryFlowTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val database: PftDatabase = TestDatabase.create()
    private val kit = RoomTestKit(database)
    private val world = QueryWorld(kit)
    private val zone = RoomTestKit.ZONE
    private val today = LocalDate.of(2026, 12, 8)
    private val now: Clock = Clock.fixed(Instant.parse("2026-12-08T04:30:00Z"), zone)
    private var navController: NavHostController? = null

    /**
     * The clock the UI's services write on: [now], moving on a millisecond at each reading so rows written at one
     * moment keep their order. It is later than every row the test clock writes (it stays in November), so a row
     * written from the screen is the newest.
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

    private fun seed() =
        blocking {
            world.start()
            kit.categories.seedDefaults()
        }

    /** The next row is written a day later, so the rows have distinct times. */
    private fun nextDay() = kit.clock.advance(Duration.ofDays(1))

    /** HDFC Bank, Home loan, ending 1234, Rs [emi] a month for 240 months; its schedule pays from HDFC (asks). */
    private fun loan(
        lender: String = "HDFC Bank",
        name: String = "Home loan",
        emi: Long = 24_500,
        schedule: EmiSchedule? = EmiSchedule(world.bank.meta.id, RuleMode.CONFIRM),
    ): Loan =
        blocking {
            kit.loanSchedules.create(
                LoanDraft(
                    lender = lender,
                    name = name,
                    accountFragment = "1234",
                    emiAmount = Paise(emi * 100),
                    firstEmiDate = LocalDate.of(2027, 1, 5),
                    tenureMonths = 240,
                    emisBeforeTracking = 0,
                    principal = Paise(500_000_000),
                    interestRateBps = 855,
                ),
                schedule,
                convertedPurchase = null,
                today = today,
            )
        }

    /** Changes the loan's EMI to Rs [emi] and nothing else. */
    private fun changeEmi(
        loan: Loan,
        emi: Long,
    ) = blocking {
        kit.loanSchedules.edit(
            loan.meta.id,
            LoanEdit(
                lender = loan.lender,
                name = loan.name,
                accountFragment = loan.accountFragment,
                emiAmount = Paise(emi * 100),
                tenureMonths = loan.tenureMonths,
                principal = loan.principal,
                interestRateBps = loan.interestRateBps,
            ),
            schedule = null,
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

    private fun tapMenu(item: String) {
        compose.onNodeWithContentDescription("More options").performClick()
        tap(item)
    }

    /** More, Loans, then the row of loan [name]; waits for the detail to have read (its subtitle). */
    private fun openDetail(
        name: String = "Home loan",
        opened: String = "HDFC Bank ··1234",
    ) {
        compose.openMore()
        tap("Loans")
        awaitText(name)
        tap(name)
        awaitText(opened)
    }

    /** A history entry: its one node reads "title, time, by Akash on Pixel, changes". */
    private fun entry(title: String) =
        SemanticsMatcher("history entry $title") { node ->
            node.description().let { it.startsWith("$title, ") && "by Akash on Pixel" in it }
        }

    private fun SemanticsNode.description(): String =
        config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().joinToString()

    private fun entries(title: String) = compose.onAllNodes(entry(title))

    private fun awaitEntry(title: String) =
        awaitMain {
            compose.waitForIdle()
            entries(title).fetchSemanticsNodes().isNotEmpty()
        }

    private fun spoken(title: String): String = entries(title).fetchSemanticsNodes().single().description()

    private fun top(title: String): Float =
        entries(title)
            .fetchSemanticsNodes()
            .single()
            .positionInRoot.y

    /** Every history entry on screen: each has the byline, which is spoken as part of its one description. */
    private fun allEntries() = compose.onAllNodes(hasContentDescription("by Akash on Pixel", substring = true))

    @Test
    fun `an edited, closed and reopened loan lists Reopened, Closed, the EMI change and Created newest first`() {
        seed()
        val home = loan()
        nextDay()
        changeEmi(home, 25_000)
        nextDay()
        blocking { kit.loanSchedules.close(home.meta.id, today) }
        nextDay()
        blocking { kit.loanSchedules.reopen(home.meta.id, today) }
        show()

        openDetail()

        awaitText("History")
        awaitEntry("Created")
        spoken("Edited") shouldContain "EMI ₹24,500.00 → ₹25,000.00"
        spoken("Created") shouldContain "Lender HDFC Bank"
        spoken("Created") shouldContain "EMI ₹24,500.00"
        allEntries().assertCountEquals(4)
        entries("Closed").assertCountEquals(1)
        entries("Reopened").assertCountEquals(1)
        val order = listOf("Reopened", "Closed", "Edited", "Created")
        order.zipWithNext().forEach { (newer, older) -> top(newer) shouldBeLessThan top(older) }
    }

    @Test
    fun `closing and reopening from the detail adds the rows to the History without leaving it`() {
        seed()
        loan()
        show()
        openDetail()
        awaitEntry("Created")
        allEntries().assertCountEquals(1)

        tapMenu("Close loan")
        awaitEntry("Closed")
        allEntries().assertCountEquals(2)

        tapMenu("Reopen loan")
        awaitEntry("Reopened")
        allEntries().assertCountEquals(3)
        top("Reopened") shouldBeLessThan top("Closed")
        top("Closed") shouldBeLessThan top("Created")
    }

    @Test
    fun `confirming an EMI early adds no row to the loan's History, the link is in the EMI's own`() {
        seed()
        loan()
        show()
        openDetail()
        awaitEntry("Created")

        tap("Confirm early")
        awaitText("Due Jan 5, 2027")
        tap("Confirm")
        awaitText("Next EMI Feb 5, 2027")

        allEntries().assertCountEquals(1)
    }

    @Test
    fun `skipping an EMI adds no row to the loan's History either`() {
        seed()
        loan()
        show()
        openDetail()
        awaitEntry("Created")

        // The next EMI's own Skip (the sheet's is not open yet), then the sheet's, which comes last.
        tap("Skip")
        awaitText("Due Jan 5, 2027")
        compose.onAllNodesWithText("Skip")[1].performClick()
        awaitText("Next EMI Feb 5, 2027")

        allEntries().assertCountEquals(1)
    }

    @Test
    fun `a loan that was deleted and brought back shows both, and Created before them`() {
        seed()
        val home = loan()
        nextDay()
        blocking { kit.loanSchedules.delete(home.meta.id) }
        nextDay()
        blocking { kit.loanSchedules.restore(home.meta.id) }
        show()

        openDetail()

        awaitEntry("Restored")
        entries("Deleted").assertCountEquals(1)
        entries("Created").assertCountEquals(1)
        top("Restored") shouldBeLessThan top("Deleted")
        top("Deleted") shouldBeLessThan top("Created")
    }

    @Test
    fun `a loan never shows another loan's rows`() {
        seed()
        loan()
        val car = loan(lender = "ICICI Bank", name = "Car loan", emi = 12_000)
        nextDay()
        changeEmi(car, 13_000)
        nextDay()
        blocking { kit.loanSchedules.close(car.meta.id, today) }
        show()

        openDetail()

        awaitEntry("Created")
        allEntries().assertCountEquals(1)
        entries("Edited").assertCountEquals(0)
        entries("Closed").assertCountEquals(0)
        spoken("Created") shouldContain "Lender HDFC Bank"
        compose.onAllNodesWithText("ICICI Bank").fetchSemanticsNodes().shouldBeEmpty()
        spoken("Created") shouldNotContain ICICI_EMI
    }

    @Test
    fun `a loan with no schedule has its History too`() {
        seed()
        loan(schedule = null)
        show()

        openDetail()

        awaitText("History")
        awaitEntry("Created")
        allEntries().assertCountEquals(1)
        compose.onAllNodesWithText("Set up EMI schedule").fetchSemanticsNodes().size shouldBe 1
    }

    @Test
    fun `an id that is not a loan pops back with the notice and draws no History`() {
        seed()
        loan()
        show()
        compose.openMore()
        tap("Loans")
        awaitText("Home loan")

        compose.runOnUiThread { navController!!.navigate(loanDetail("no such loan")) }

        awaitText("That loan no longer exists")
        compose.onAllNodesWithText("History").fetchSemanticsNodes().shouldBeEmpty()
        allEntries().assertCountEquals(0)
    }

    @Test
    fun `the History says nothing to the log`() {
        seed()
        val home = loan()
        nextDay()
        changeEmi(home, 25_000)
        show()
        ShadowLog.clear()

        openDetail()
        awaitEntry("Edited")

        ShadowLog.getLogs().filter { it.tag == SafeLog.TAG }.shouldBeEmpty()
    }

    private companion object {
        /** The other loan's EMI as the History would write it. */
        const val ICICI_EMI = "₹12,000.00"
    }
}
