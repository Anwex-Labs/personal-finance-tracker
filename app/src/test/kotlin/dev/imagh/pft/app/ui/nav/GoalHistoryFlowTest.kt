package dev.imagh.pft.app.ui.nav

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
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
import dev.imagh.pft.ledger.goal.Goal
import dev.imagh.pft.ledger.goal.GoalDraft
import dev.imagh.pft.ledger.goal.GoalEdit
import dev.imagh.pft.money.Paise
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
 * The History section of the goal detail end to end (slice G5d, plan GD8, GD12): real in-memory Room, the real
 * navigation host and the real goal services. A goal is created, edited, archived, deleted and restored through
 * `GoalService` (its clock is the test clock, which a test advances so the rows have distinct times) or through the
 * screens (which write on the UI clock, later than every row the test clock writes), and what the detail shows is
 * read from the stored audit rows, never hand-inserted ones. "Today" is 8 Dec 2026 in Kolkata. Amounts and dates read
 * in the test locale (en-US, Indian grouping, two decimals).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h2400dp-xxhdpi")
class GoalHistoryFlowTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val database: PftDatabase = TestDatabase.create()
    private val kit = RoomTestKit(database)
    private val world = QueryWorld(kit)
    private val now: Clock = Clock.fixed(Instant.parse("2026-12-08T04:30:00Z"), RoomTestKit.ZONE)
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

    private fun seed() = blocking { world.start() }

    /** The next row is written a day later, so the rows have distinct times. */
    private fun nextDay() = kit.clock.advance(Duration.ofDays(1))

    /** A goal of ₹1,00,000 with ₹40,000 saved before tracking, to be had by 31 Mar 2027. */
    private fun goal(name: String = "Emergency fund"): Goal =
        blocking {
            kit.goals.create(
                GoalDraft(name, Paise(10_000_000), LocalDate.of(2027, 3, 31), savedBeforeTracking = Paise(4_000_000)),
            )
        }

    /** Changes the goal's target to Rs [rupees] and nothing else. */
    private fun changeTarget(
        goal: Goal,
        rupees: Long,
    ) = blocking {
        kit.goals.edit(
            goal.meta.id,
            GoalEdit(goal.name, Paise(rupees * 100), goal.targetDate, goal.savedBeforeTracking),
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

    /** More, Goals, then the row of goal [name]; waits for the detail to have read (its History). */
    private fun openDetail(name: String = "Emergency fund") {
        compose.openMore()
        tap("Goals")
        awaitText(name)
        tap(name)
        awaitText("History")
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
    fun `a goal created, edited and archived lists them newest first with what changed`() {
        seed()
        val fund = goal()
        nextDay()
        changeTarget(fund, 150_000)
        nextDay()
        blocking { kit.goals.archive(fund.meta.id) }
        show()
        compose.openMore()
        tap("Goals")
        awaitText("Archived (1)")
        tap("Archived (1)")
        awaitText("Emergency fund")
        tap("Emergency fund")

        awaitEntry("Archived")

        allEntries().assertCountEquals(3)
        spoken("Edited") shouldContain "Target ₹1,00,000.00 → ₹1,50,000.00"
        spoken("Created") shouldContain "Target ₹1,00,000.00"
        spoken("Created") shouldContain "Target date Mar 31, 2027"
        spoken("Created") shouldContain "Already saved ₹40,000.00"
        top("Archived") shouldBeLessThan top("Edited")
        top("Edited") shouldBeLessThan top("Created")
    }

    @Test
    fun `Archive and Unarchive from the detail add their rows to the History without leaving it`() {
        seed()
        goal()
        show()
        openDetail()
        allEntries().assertCountEquals(1)

        tapMenu("Archive")
        awaitEntry("Archived")
        allEntries().assertCountEquals(2)

        tapMenu("Unarchive")
        awaitEntry("Unarchived")
        allEntries().assertCountEquals(3)
        top("Unarchived") shouldBeLessThan top("Archived")
        top("Archived") shouldBeLessThan top("Created")
        navController!!.currentDestination?.route shouldBe Routes.GOAL_DETAIL
    }

    @Test
    fun `an edit saved in the form shows in the History on return`() {
        seed()
        goal()
        show()
        openDetail()
        allEntries().assertCountEquals(1)

        tap("Edit")
        awaitText("Edit goal")
        compose.onNode(hasSetTextAction() and hasText("Name")).performTextReplacement("Rainy day")
        tap("Save")

        awaitEntry("Edited")
        allEntries().assertCountEquals(2)
        spoken("Edited") shouldContain "Name Emergency fund → Rainy day"
        top("Edited") shouldBeLessThan top("Created")
    }

    @Test
    fun `a contribution adds no row to the goal's History, the link is in the transaction's own`() {
        seed()
        val fund = goal()
        nextDay()
        val saved = blocking { world.spend(QueryWorld.ist(2026, 11, 5), world.item(100_000)) }
        blocking { kit.goalLinks.link(saved.transaction.meta.id, fund.meta.id) }
        show()

        openDetail()

        awaitEntry("Created")
        allEntries().assertCountEquals(1)
        val trail = blocking { kit.auditQueries.forTransaction(saved.transaction.meta.id) }
        trail.count { "goal_id" in it.changes } shouldBe 1
    }

    @Test
    fun `a goal never shows another goal's rows`() {
        seed()
        goal()
        val trip = goal("Goa trip")
        nextDay()
        changeTarget(trip, 75_000)
        nextDay()
        blocking { kit.goals.archive(trip.meta.id) }
        show()

        openDetail()

        awaitEntry("Created")
        allEntries().assertCountEquals(1)
        entries("Edited").assertCountEquals(0)
        entries("Archived").assertCountEquals(0)
        spoken("Created") shouldNotContain "₹75,000.00"
    }

    @Test
    fun `a goal that was deleted and brought back shows both, and Created before them`() {
        seed()
        val fund = goal()
        nextDay()
        blocking { kit.goals.delete(fund.meta.id) }
        nextDay()
        blocking { kit.goals.restore(fund.meta.id) }
        show()

        openDetail()

        awaitEntry("Restored")
        allEntries().assertCountEquals(3)
        top("Restored") shouldBeLessThan top("Deleted")
        top("Deleted") shouldBeLessThan top("Created")
    }

    @Test
    fun `the History says nothing to the log`() {
        seed()
        val fund = goal()
        nextDay()
        changeTarget(fund, 150_000)
        show()
        ShadowLog.clear()

        openDetail()
        awaitEntry("Edited")

        ShadowLog.getLogs().filter { it.tag == SafeLog.TAG }.shouldBeEmpty()
        // Under any tag: the goal's name and its new target are user content.
        ShadowLog
            .getLogs()
            .map { "${it.msg} ${it.throwable}" }
            .filter { "Emergency fund" in it || "1,50,000" in it }
            .shouldBeEmpty()
    }
}
