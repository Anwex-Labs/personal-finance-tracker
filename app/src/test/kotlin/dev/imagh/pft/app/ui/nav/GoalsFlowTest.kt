package dev.imagh.pft.app.ui.nav

import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.ledger.goal.Goal
import dev.imagh.pft.ledger.goal.GoalDraft
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.TxnState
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
 * The Goals screen end to end (slice G5a, plan GD12, GD13): real in-memory Room, the real navigation host and the
 * real goal services. It asserts what is on screen and what a screen reader is given, never that anything was called.
 * "Today" is 8 Dec 2026 in Kolkata. Amounts read in the test locale (en-US, Indian grouping, two decimals).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h1400dp-xxhdpi")
class GoalsFlowTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val database: PftDatabase = TestDatabase.create()
    private val kit = RoomTestKit(database)
    private val world = QueryWorld(kit)
    private val now = Clock.fixed(Instant.parse("2026-12-08T04:30:00Z"), RoomTestKit.ZONE)

    @After
    fun closeDatabase() = database.closeWhenIdle()

    private fun <T> blocking(block: suspend () -> T): T = runBlocking { block() }

    private fun goal(
        name: String,
        target: Long,
        saved: Long,
        by: LocalDate? = null,
    ): Goal = blocking { kit.goals.create(GoalDraft(name, Paise(target * 100), by, Paise(saved * 100))) }

    /**
     * Three active goals (one with a date, one part unverified, one reached) and an archived one, made in an order that
     * is neither the listed one nor its reverse.
     */
    private fun seedGoals() {
        blocking { world.start() }
        val trip = goal("Goa trip", target = 60_000, saved = 10_000)
        goal("New laptop", target = 80_000, saved = 85_000)
        goal("Emergency fund", target = 100_000, saved = 10_000, by = LocalDate.of(2027, 3, 31))
        val wedding = goal("Wedding gift", target = 25_000, saved = 25_000)
        blocking {
            val auto = world.row("auto", ist(2026, 12, 1), type = TransactionType.INCOME, amount = 5_000_00)
            kit.transactionRepository.update(auto.copy(state = TxnState.UNVERIFIED, goalId = trip.meta.id))
            kit.goals.archive(wedding.meta.id)
        }
    }

    private fun show() {
        compose.setContent {
            val navController = rememberNavController()
            PftTheme(ThemePrefs(dynamicColor = false)) {
                PftNavHost(
                    AppServices(database, EpochMillis.clock(), kit.auditLog),
                    hasIdentity = true,
                    navController = navController,
                    clock = { now },
                    catchUpRuns = MutableStateFlow(0),
                )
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

    /** More, then its "Goals" row; waits for the screen to have read (its subtitle says how many are active). */
    private fun openGoals(subtitle: String) {
        compose.openMore()
        compose.onNodeWithText("Goals").performClick()
        awaitText(subtitle)
    }

    private fun top(text: String) =
        compose
            .onNodeWithText(text)
            .fetchSemanticsNode()
            .boundsInRoot.top

    private fun row(name: String): SemanticsNode = compose.onNodeWithText(name).fetchSemanticsNode()

    private fun SemanticsNode.texts(): List<String> =
        config
            .getOrNull(SemanticsProperties.Text)
            .orEmpty()
            .map { it.text }
            .sorted()

    private fun SemanticsNode.descriptions(): List<String> =
        config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()

    @Test
    fun `More lists Goals under Loans with its words, and tapping it opens the screen`() {
        seedGoals()
        show()
        compose.openMore()

        compose.onNodeWithText("Savings targets").assertIsDisplayed()
        (top("Goals") > top("Loans")) shouldBe true
        compose.onNodeWithText("Goals").performClick()

        awaitText("3 active")
        // A pushed screen: the tab bar is hidden and Back returns to More.
        compose.tabCount() shouldBe 0
        compose.onNodeWithContentDescription("Back").performClick()
        awaitText("Categories")
        compose.tabCount() shouldBe TAB_ORDER.size
    }

    @Test
    fun `an active goal is one row saying its name, saved of target, month, percentage and meter, each once`() {
        seedGoals()
        show()
        openGoals("3 active")

        val fund = row("Emergency fund")
        fund.texts() shouldBe listOf("10%", "Emergency fund", "₹10,000.00 of ₹1,00,000.00 · by Mar 2027")
        // The meter's words only: the icon is silent.
        fund.descriptions() shouldBe listOf("Progress meter")
    }

    @Test
    fun `a goal with unverified money says how much, and its meter says part of it is unverified`() {
        seedGoals()
        show()
        openGoals("3 active")

        val trip = row("Goa trip")
        trip.texts() shouldBe listOf("25%", "Goa trip", "₹15,000.00 of ₹60,000.00", "₹5,000.00 unverified")
        trip.descriptions() shouldBe listOf("Progress meter, part of it unverified")
    }

    @Test
    fun `a reached goal says Reached once`() {
        seedGoals()
        show()
        openGoals("3 active")

        val laptop = row("New laptop")
        laptop.texts() shouldBe listOf("100%", "New laptop", "₹85,000.00 of ₹80,000.00")
        laptop.descriptions() shouldBe listOf("Progress meter")
        // The pill is its own node (as every list's status pill is): one in the whole screen, on this goal's row.
        val pill = row("Reached")
        pill.texts() shouldBe listOf("Reached")
        (pill.boundsInRoot.top >= laptop.boundsInRoot.top) shouldBe true
        (pill.boundsInRoot.bottom <= laptop.boundsInRoot.bottom) shouldBe true
    }

    @Test
    fun `active goals are listed by name above the collapsed Archived section`() {
        seedGoals()
        show()
        openGoals("3 active")

        val order = listOf("Emergency fund", "Goa trip", "New laptop", "Archived (1)")
        order.map(::top) shouldBe order.map(::top).sorted()
        has("Wedding gift") shouldBe false

        compose.onNodeWithText("Archived (1)").performClick()
        awaitText("Wedding gift")

        (top("Wedding gift") > top("Archived (1)")) shouldBe true
    }

    @Test
    fun `a goal row is not tappable while there is no detail, and the add button is the only other action`() {
        seedGoals()
        show()
        openGoals("3 active")

        compose
            .onAllNodes(hasText("Emergency fund") and (hasClickAction() or hasAnyAncestor(hasClickAction())))
            .fetchSemanticsNodes()
            .size shouldBe 0
        // Back, the add button and the Archived header, nothing else.
        compose.onNodeWithContentDescription("Add goal").assertIsDisplayed()
        compose.onAllNodes(hasClickAction()).fetchSemanticsNodes().size shouldBe 3
    }

    @Test
    fun `with no goals it says so and explains what to do`() {
        blocking { world.start() }
        show()
        openGoals("None yet")

        compose.onNodeWithText("No goals yet").assertIsDisplayed()
        compose
            .onNodeWithText("Set a savings target, then add transactions to it from their detail.")
            .assertIsDisplayed()
    }
}
