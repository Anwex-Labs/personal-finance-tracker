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
import dev.imagh.pft.ledger.goal.Goal
import dev.imagh.pft.ledger.goal.GoalDraft
import dev.imagh.pft.ledger.ids.TransactionId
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
 * The goal actions of the transaction detail end to end (slice G6b, plan GD4, GD5, GD12): real in-memory Room, the
 * real navigation host and the real goal services. Money is added to a goal and taken out of it, and what the detail,
 * the goal, the history and the stored rows say is read after each. "Now" is 15 Nov 2026 10:00 in Kolkata; the
 * expense is that morning's.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h2400dp-xxhdpi")
class TransactionGoalFlowTest {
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

    /** The household, the seeded categories and Lunch of Rs 250. */
    private fun seed() =
        blocking {
            world.start()
            kit.categories.seedDefaults()
            lunch =
                kit.transactions
                    .create(
                        TransactionDraft(
                            TransactionType.EXPENSE,
                            Paise(rs(250)),
                            ist(2026, 11, 15, 9),
                            world.bank.meta.id,
                            title = "Lunch",
                            lines = listOf(world.item(rs(250), world.groceries)),
                        ),
                    ).transaction.meta.id
        }

    private fun lunchId(): TransactionId = checkNotNull(lunch)

    private fun goal(name: String): Goal = blocking { kit.goals.create(GoalDraft(name, Paise(rs(1_000)))) }

    private fun loan() =
        blocking {
            kit.loans.create(
                LoanDraft(
                    "HDFC Bank",
                    "Home loan",
                    emiAmount = Paise(rs(2_500)),
                    firstEmiDate = LocalDate.of(2026, 12, 5),
                ),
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

    private fun tap(text: String) = compose.onNodeWithText(text).performClick()

    private fun back() = compose.onNodeWithContentDescription("Back").performClick()

    private fun route() = navController!!.currentDestination?.route

    private fun awaitRoute(route: String) =
        awaitMain {
            compose.waitForIdle()
            route() == route
        }

    private fun SemanticsNode.says(words: String): Boolean =
        config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text.contains(words) } ||
            config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it.contains(words) }

    /** How many nodes of the merged tree say [words], in their text or their description. */
    private fun nodesSaying(words: String): Int =
        compose
            .onAllNodes(SemanticsMatcher("says $words") { it.says(words) })
            .fetchSemanticsNodes()
            .size

    private fun openMenu() {
        compose.onNodeWithContentDescription("More options").performClick()
        compose.waitForIdle()
    }

    private fun closeMenu() {
        Espresso.pressBack()
        compose.waitForIdle()
    }

    /** Opens the detail of [id] (an income or a transfer has no row on Home to tap) and waits for it to have read. */
    private fun openDetail(id: String = lunchId().value) {
        compose.runOnUiThread { navController!!.navigate(Routes.transactionDetail(id)) }
        awaitRoute(Routes.TRANSACTION_DETAIL)
        awaitText(DETAIL_MARKER)
    }

    private fun addToGoal(name: String) {
        openMenu()
        tap("Add to goal")
        awaitText(name)
        tap(name)
    }

    /** The "Goal" fact as one node: the label and the goal's name. */
    private fun goalFact(name: String) = compose.onNode(hasText("Goal") and hasText(name))

    private fun awaitFact(name: String) =
        awaitMain {
            compose.waitForIdle()
            compose.onAllNodes(hasText("Goal") and hasText(name)).fetchSemanticsNodes().isNotEmpty()
        }

    private fun stored(id: TransactionId) = checkNotNull(blocking { kit.transactionRepository.get(id) })

    private fun trail(id: TransactionId) = blocking { kit.trailOf("ledger_transaction", id.value) }.map { it.action }

    private fun goalRow(goal: Goal) = blocking { kit.goalRepository.get(goal.meta.id) }

    private fun logLines() = ShadowLog.getLogs().filter { it.tag == SafeLog.TAG }.map { it.msg }

    // --- what the overflow offers

    @Test
    fun `an expense, an income and a transfer each offer Add to goal and no Remove from goal`() {
        seed()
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

        listOf(lunchId().value, income, moved.out.transaction.meta.id.value).forEach { id ->
            openDetail(id)

            openMenu()
            has("Add to goal") shouldBe true
            has("Remove from goal") shouldBe false
            closeMenu()
            has("Goal") shouldBe false
            back()
            awaitRoute(Routes.HOME)
        }
    }

    // --- add, the fact, the goal, remove

    @Test
    fun `adding shows the Goal fact, the goal counts it, and Remove from goal clears both`() {
        seed()
        val car = goal("Car")
        show()
        openDetail()
        has("Goal") shouldBe false

        openMenu()
        tap("Add to goal")
        awaitText("₹0.00 of ₹1,000.00")
        tap("Car")
        awaitFact("Car")

        nodesSaying("Added to goal Car") shouldBe 1
        stored(lunchId()).goalId shouldBe car.meta.id
        trail(lunchId()) shouldBe listOf(AuditAction.CREATE, AuditAction.UPDATE)

        // The fact opens the goal, which counts the expense.
        goalFact("Car").performClick()
        awaitRoute(Routes.GOAL_DETAIL)
        awaitText("of ₹1,000.00")
        compose.onNodeWithContentDescription("Saved, ₹250.00").assertExists()
        compose.onNodeWithText("25%", substring = true).assertExists()
        nodesSaying("Lunch") shouldBe 1
        back()
        awaitRoute(Routes.TRANSACTION_DETAIL)

        openMenu()
        has("Add to goal") shouldBe false
        tap("Remove from goal")
        awaitMain {
            compose.waitForIdle()
            !has("Goal")
        }
        nodesSaying("Removed from goal") shouldBe 1
        stored(lunchId()).goalId shouldBe null
        trail(lunchId()) shouldBe listOf(AuditAction.CREATE, AuditAction.UPDATE, AuditAction.UPDATE)

        // And the goal no longer counts it.
        compose.runOnUiThread { navController!!.navigate(goalDetail(car.meta.id.value)) }
        awaitText("Add a transaction to this goal from its detail")
        compose.onNodeWithContentDescription("Saved, ₹0.00").assertExists()
        nodesSaying("Lunch") shouldBe 0
    }

    @Test
    fun `a transfer opened from the incoming leg's row shows the same fact`() {
        seed()
        goal("Car")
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
        val out = moved.out.transaction.meta.id
        val into = moved.into.transaction.meta.id
        show()
        openDetail(out.value)
        addToGoal("Car")
        awaitFact("Car")
        back()
        awaitRoute(Routes.HOME)

        openDetail(into.value)

        goalFact("Car").assertExists()
        openMenu()
        has("Remove from goal") shouldBe true
        has("Add to goal") shouldBe false
        stored(out).goalId shouldBe null
        (stored(into).goalId != null) shouldBe true
    }

    @Test
    fun `a converted purchase offers no Add to goal`() {
        seed()
        goal("Car")
        val home = loan()
        blocking { kit.loanLinks.markConverted(lunchId(), home.meta.id) }
        show()
        openDetail()

        openMenu()

        has("Unlink from loan") shouldBe true
        has("Add to goal") shouldBe false
    }

    @Test
    fun `an expense in a goal offers no Converted to EMI but still Link to a loan`() {
        seed()
        val car = goal("Car")
        loan()
        blocking { kit.goalLinks.link(lunchId(), car.meta.id) }
        show()
        openDetail()

        openMenu()

        has("Remove from goal") shouldBe true
        has("Link to a loan") shouldBe true
        has("Converted to EMI") shouldBe false
    }

    // --- a goal that is gone

    @Test
    fun `a deleted goal reads deleted goal, cannot be tapped and still offers Remove from goal`() {
        seed()
        val car = goal("Car")
        blocking {
            kit.goalLinks.link(lunchId(), car.meta.id)
            kit.goals.delete(car.meta.id)
        }
        show()
        openDetail()

        goalFact("deleted goal").assertExists()
        compose
            .onNode(hasText("deleted goal") and (hasClickAction() or hasAnyAncestor(hasClickAction())))
            .assertDoesNotExist()

        openMenu()
        tap("Remove from goal")
        awaitGone("deleted goal")
        stored(lunchId()).goalId shouldBe null
    }

    @Test
    fun `an archived goal is still named and opens its detail`() {
        seed()
        val car = goal("Car")
        blocking {
            kit.goalLinks.link(lunchId(), car.meta.id)
            kit.goals.archive(car.meta.id)
        }
        show()
        openDetail()

        goalFact("Car").performClick()

        awaitRoute(Routes.GOAL_DETAIL)
        awaitText("of ₹1,000.00")
    }

    @Test
    fun `a goal found gone on its own detail pops back with the fixed notice`() {
        seed()
        val car = goal("Car")
        blocking { kit.goalLinks.link(lunchId(), car.meta.id) }
        show()
        openDetail()
        awaitFact("Car")
        blocking { kit.goals.delete(car.meta.id) }

        goalFact("Car").performClick()

        awaitText("That goal no longer exists")
        awaitFact("deleted goal")
        route() shouldBe Routes.TRANSACTION_DETAIL

        // Once said, it is not said again when this screen is composed anew.
        compose.mainClock.advanceTimeBy(11_000)
        awaitGone("That goal no longer exists")
        compose.editFromDetail()
        back()
        awaitRoute(Routes.TRANSACTION_DETAIL)
        awaitFact("deleted goal")
        compose.waitForIdle()
        has("That goal no longer exists") shouldBe false
    }

    /** Links Lunch to a goal, opens that goal from Lunch's detail and deletes it there, back to the detail. */
    private fun deleteGoalFromHere(): Goal {
        seed()
        val car = goal("Car")
        blocking { kit.goalLinks.link(lunchId(), car.meta.id) }
        show()
        openDetail()
        goalFact("Car").performClick()
        awaitRoute(Routes.GOAL_DETAIL)
        awaitText("of ₹1,000.00")
        openMenu()
        tap("Delete")
        awaitRoute(Routes.TRANSACTION_DETAIL)
        awaitText("Goal deleted")
        return car
    }

    @Test
    fun `a goal deleted from a detail opened here is offered back, and Undo names it again`() {
        val car = deleteGoalFromHere()
        awaitFact("deleted goal")

        tap("Undo")

        awaitFact("Car")
        goalRow(car)?.meta?.isDeleted shouldBe false
        blocking { kit.trailOf("goal", car.meta.id.value) }.map { it.action } shouldBe
            listOf(AuditAction.CREATE, AuditAction.DELETE, AuditAction.RESTORE)
    }

    @Test
    fun `leaving the detail ends the Undo offer of a deleted goal for good`() {
        val car = deleteGoalFromHere()

        // The form is pushed over the detail, which stays on the back stack with its saved state.
        compose.editFromDetail()
        back()
        awaitRoute(Routes.TRANSACTION_DETAIL)
        awaitFact("deleted goal")
        compose.waitForIdle()

        has("Goal deleted") shouldBe false
        has("Undo") shouldBe false
        goalRow(car)?.meta?.isDeleted shouldBe true
    }

    // --- the picker

    @Test
    fun `the picker lists the active goals by name, without the archived one`() {
        seed()
        goal("trip")
        goal("Car")
        val old = goal("Bike")
        blocking { kit.goals.archive(old.meta.id) }
        show()
        openDetail()

        openMenu()
        tap("Add to goal")
        awaitText("Car")

        has("trip") shouldBe true
        has("Bike") shouldBe false
        has("New goal") shouldBe false
        val car =
            compose
                .onNodeWithText("Car")
                .fetchSemanticsNode()
                .positionInRoot.y
        val trip =
            compose
                .onNodeWithText("trip")
                .fetchSemanticsNode()
                .positionInRoot.y
        (car < trip) shouldBe true
    }

    @Test
    fun `with no active goal the picker says so, and New goal opens the empty form and the picker then lists it`() {
        seed()
        show()
        openDetail()
        openMenu()
        tap("Add to goal")
        awaitText("No goals yet")

        tap("New goal")

        awaitRoute(Routes.GOAL_EDIT)
        awaitText("Target amount")
        compose.onNodeWithText("Name").performTextInput("Car")
        compose.onNodeWithText("Target amount").performTextInput("1000")
        tap("Save")
        awaitRoute(Routes.TRANSACTION_DETAIL)
        awaitText(DETAIL_MARKER)
        compose.waitForIdle()
        // The sheet was taken away when the form was asked for: it is not there again on the way back.
        has("Add to goal") shouldBe false

        addToGoal("Car")
        awaitFact("Car")
        stored(lunchId()).goalId shouldBe blocking { kit.goalRepository.allLive() }.single().meta.id
    }

    @Test
    fun `a goal archived while the picker was open is refused in fixed words, writing and logging nothing`() {
        seed()
        val car = goal("Car")
        show()
        openDetail()
        openMenu()
        tap("Add to goal")
        awaitText("Car")
        blocking { kit.goals.archive(car.meta.id) }
        ShadowLog.clear()

        tap("Car")

        awaitText("That goal is archived")
        blocking { database.awaitSettled() }
        stored(lunchId()).goalId shouldBe null
        trail(lunchId()) shouldBe listOf(AuditAction.CREATE)
        logLines().shouldBeEmpty()
    }
}
