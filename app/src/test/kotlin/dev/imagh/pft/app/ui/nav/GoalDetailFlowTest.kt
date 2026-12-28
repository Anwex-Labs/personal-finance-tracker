package dev.imagh.pft.app.ui.nav

import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import dev.imagh.pft.app.data.PftDatabase
import dev.imagh.pft.app.data.QueryWorld
import dev.imagh.pft.app.data.QueryWorld.Companion.ist
import dev.imagh.pft.app.data.audit.RoomAuditLog
import dev.imagh.pft.app.data.common.EpochMillis
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.app.testing.closeWhenIdle
import dev.imagh.pft.app.testing.testAppLock
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.common.ProgressMeterTags
import dev.imagh.pft.app.ui.goals.FailingAudit
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.audit.AuditLog
import dev.imagh.pft.ledger.goal.Goal
import dev.imagh.pft.ledger.goal.GoalDraft
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.ledger.transaction.TransactionDraft
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.TransferDraft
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
 * The goal detail end to end (slice G5c, plan GD6, GD7, GD12, GD13): real in-memory Room, the real navigation host and
 * the real goal services, with contributions linked through `GoalLinks`. It asserts what is on screen, what a screen
 * reader is given and what is stored. "Today" is 8 Dec 2026 in Kolkata. Dates and amounts read in the test locale
 * (en-US, Indian grouping, two decimals).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h2000dp-xxhdpi")
class GoalDetailFlowTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val database: PftDatabase = TestDatabase.create()
    private val audit = FailingAudit(RoomAuditLog(database.auditDao()))
    private val kit = RoomTestKit(database, auditLog = audit)
    private val world = QueryWorld(kit)
    private val now = Clock.fixed(Instant.parse("2026-12-08T04:30:00Z"), RoomTestKit.ZONE)
    private var navController: NavHostController? = null

    @After
    fun closeDatabase() = database.closeWhenIdle()

    private fun <T> blocking(block: suspend () -> T): T = runBlocking { block() }

    private fun goal(
        name: String = "Emergency fund",
        target: Long = 100_000,
        before: Long = 0,
        by: LocalDate? = null,
    ): Goal = blocking { kit.goals.create(GoalDraft(name, Paise(target * 100), by, Paise(before * 100))) }

    /** An expense or income of [rupees] on [at], titled [title], linked to [goal]. */
    private fun contribute(
        goal: Goal,
        title: String,
        rupees: Long,
        at: Instant,
        type: TransactionType = TransactionType.EXPENSE,
        verified: Boolean = true,
    ): TransactionId =
        blocking {
            val category = if (type == TransactionType.INCOME) world.salary else world.travel
            val saved =
                kit.transactions.create(
                    TransactionDraft(
                        type,
                        Paise(rupees * 100),
                        at,
                        world.bank.meta.id,
                        title = title,
                        lines = listOf(world.item(rupees * 100, category)),
                    ),
                )
            val id = saved.transaction.meta.id
            kit.goalLinks.link(id, goal.meta.id)
            if (!verified) {
                val stored = checkNotNull(kit.transactionRepository.get(id))
                kit.transactionRepository.update(stored.copy(state = TxnState.UNVERIFIED))
            }
            id
        }

    /**
     * The mockup's fund: ₹40,000 before tracking, an income of ₹3,000, an unverified expense of ₹4,000 and a
     * transfer of ₹8,000, so ₹55,000 of ₹1,00,000 by 31 Mar 2027. Linked in an order that is not the listed one.
     */
    private fun fund(): Goal {
        val fund = goal(before = 40_000, by = LocalDate.of(2027, 3, 31))
        contribute(fund, "Index fund SIP", 4_000, ist(2026, 12, 3), verified = false)
        contribute(fund, "Gift from parents", 3_000, ist(2026, 11, 14), TransactionType.INCOME)
        blocking {
            val transfer =
                kit.transfers.create(
                    TransferDraft(world.bank.meta.id, world.savings.meta.id, Paise(800_000), ist(2026, 12, 5)),
                )
            kit.goalLinks.link(transfer.out.transaction.meta.id, fund.meta.id)
        }
        return fund
    }

    private fun seed() = blocking { world.start() }

    private fun show(auditLog: AuditLog = audit) {
        compose.setContent {
            val controller = rememberNavController()
            navController = controller
            PftTheme(ThemePrefs(dynamicColor = false)) {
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

    private fun tap(text: String) = compose.onNodeWithText(text).performClick()

    private fun awaitRoute(route: String) =
        awaitMain {
            compose.waitForIdle()
            navController!!.currentDestination?.route == route
        }

    private fun tapMenu(item: String) {
        compose.onNodeWithContentDescription("More options").performClick()
        tap(item)
    }

    private fun back() = compose.onNodeWithContentDescription("Back").performClick()

    private fun SemanticsNode.says(words: String): Boolean =
        config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text.contains(words) } ||
            config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it.contains(words) }

    private fun saying(words: String) = compose.onAllNodes(SemanticsMatcher("says $words") { it.says(words) })

    /** How many nodes of the merged tree say [words], in their text or their description. */
    private fun nodesSaying(words: String): Int = saying(words).fetchSemanticsNodes().size

    /** The one row of the merged tree that says [words]. */
    private fun row(words: String) = compose.onNode(SemanticsMatcher("says $words") { it.says(words) })

    private fun descriptionsOf(words: String): List<String> =
        row(words)
            .fetchSemanticsNode()
            .config
            .getOrNull(SemanticsProperties.ContentDescription)
            .orEmpty()

    private fun SemanticsNode.top() = positionInRoot.y

    private fun stored(goal: Goal): Goal? = blocking { kit.goalRepository.get(goal.meta.id) }

    private fun trail(goal: Goal) = blocking { kit.trailOf("goal", goal.meta.id.value) }.map { it.action }

    /** More, Goals, then the goal's row; waits for the detail to have read (its hero's caption). */
    private fun openDetail(
        name: String = "Emergency fund",
        of: String = "of ₹1,00,000.00",
    ) {
        compose.openMore()
        tap("Goals")
        awaitText(name)
        tap(name)
        awaitText(of)
    }

    // ---- the header and what it says ----

    @Test
    fun `tapping a goal opens its detail with its saved amount, meter, pace line and note`() {
        seed()
        fund()
        show()
        openDetail()

        navController!!.currentDestination?.route shouldBe Routes.GOAL_DETAIL
        compose.tabCount() shouldBe 0
        nodesSaying("Emergency fund") shouldBe 1
        compose.onNodeWithContentDescription("Saved, ₹55,000.00").assertIsDisplayed()
        compose
            .onNodeWithTag(ProgressMeterTags.ROOT, useUnmergedTree = true)
            .assertContentDescriptionEquals("Progress meter, part of it unverified")
        compose
            .onNodeWithText("55% · ₹45,000.00 to go · by Mar 31, 2027 · ₹11,250.00 a month")
            .assertIsDisplayed()
        compose
            .onNodeWithText("Includes ₹40,000.00 saved before tracking · ₹4,000.00 unverified")
            .assertIsDisplayed()
        // The meter, the line and the note are read together, as one group.
        val progress = row("55% · ").fetchSemanticsNode()
        progress.says("Progress meter, part of it unverified") shouldBe true
        progress.says("saved before tracking") shouldBe true

        back()
        awaitRoute(Routes.GOALS)
    }

    // ---- the contributions ----

    @Test
    fun `contributions are listed newest first, a transfer once, each dated and spoken once`() {
        seed()
        fund()
        show()
        openDetail()

        compose.onNodeWithText("Contributions").assertIsDisplayed()
        descriptionsOf("HDFC → SBI") shouldBe listOf("Transfer, Dec 5, HDFC → SBI, Transfer, ₹8,000.00")
        descriptionsOf("Index fund SIP") shouldBe
            listOf("Index fund SIP, Dec 3, Travel, HDFC, Expense, ₹4,000.00, Needs review")
        descriptionsOf("Gift from parents") shouldBe
            listOf("Gift from parents, Nov 14, Salary, HDFC, Income, ₹3,000.00")
        val order =
            listOf("HDFC → SBI", "Index fund SIP", "Gift from parents")
                .map { row(it).fetchSemanticsNode().top() }
        order shouldBe order.sorted()
    }

    @Test
    fun `a contribution opens its transaction detail and Back returns to the goal`() {
        seed()
        fund()
        show()
        openDetail()

        row("Index fund SIP").performClick()
        awaitRoute(Routes.TRANSACTION_DETAIL)
        compose.leaveDetail()

        awaitRoute(Routes.GOAL_DETAIL)
        awaitText("of ₹1,00,000.00")
    }

    @Test
    fun `past 24 contributions it lists the newest 24 and says how many are earlier`() {
        seed()
        val fund = goal()
        repeat(26) { contribute(fund, "Deposit %02d".format(it + 1), 100, ist(2026, 11, it + 1)) }
        show()
        openDetail()

        awaitText("and 2 earlier")
        nodesSaying("Deposit ") shouldBe 24
        nodesSaying("Deposit 03") shouldBe 1
        nodesSaying("Deposit 02") shouldBe 0
        compose
            .onAllNodes(hasText("and 2 earlier") and (hasClickAction() or hasAnyAncestor(hasClickAction())))
            .fetchSemanticsNodes()
            .size shouldBe 0
    }

    @Test
    fun `a goal with no contributions and no date says how to add one`() {
        seed()
        goal("New phone", target = 30_000)
        show()
        openDetail("New phone", "of ₹30,000.00")

        compose.onNodeWithText("Contributions").assertIsDisplayed()
        compose.onNodeWithText("Add a transaction to this goal from its detail").assertIsDisplayed()
        compose.onNodeWithText("0% · ₹30,000.00 to go").assertIsDisplayed()
        compose.onNodeWithContentDescription("Saved, ₹0.00").assertIsDisplayed()
    }

    @Test
    fun `a reached goal reads Reached and a passed date says so`() {
        seed()
        goal("New laptop", target = 80_000, before = 85_000)
        goal("Goa trip", target = 60_000, before = 18_000, by = LocalDate.of(2026, 10, 2))
        show()
        openDetail("New laptop", "of ₹80,000.00")

        compose.onNodeWithText("Reached").assertIsDisplayed()
        nodesSaying("Reached") shouldBe 1
        compose.onNodeWithContentDescription("Saved, ₹85,000.00").assertIsDisplayed()

        back()
        awaitText("Goa trip")
        tap("Goa trip")
        awaitText("30% · ₹42,000.00 to go · Target date passed")
    }

    // ---- archive and unarchive ----

    @Test
    fun `Archive keeps the screen and moves the goal to the second section, and Unarchive brings it back`() {
        seed()
        val fund = fund()
        show()
        openDetail()

        tapMenu("Archive")
        awaitText("Archived")
        navController!!.currentDestination?.route shouldBe Routes.GOAL_DETAIL
        stored(fund)?.meta?.isArchived shouldBe true

        back()
        awaitText("0 active")
        has("Emergency fund") shouldBe false
        tap("Archived (1)")
        awaitText("Emergency fund")
        tap("Emergency fund")
        awaitText("of ₹1,00,000.00")

        tapMenu("Unarchive")
        awaitMain {
            compose.waitForIdle()
            !has("Archived")
        }
        stored(fund)?.meta?.isArchived shouldBe false
        back()
        awaitText("1 active")
        trail(fund) shouldBe listOf(AuditAction.CREATE, AuditAction.ARCHIVE, AuditAction.UNARCHIVE)
    }

    @Test
    fun `a failed Archive says so and changes nothing`() {
        seed()
        val fund = goal()
        show()
        openDetail()
        audit.failure = IllegalStateException("secret 4242")

        tapMenu("Archive")

        awaitText("Couldn't archive. Try again.")
        nodesSaying("4242") shouldBe 0
        stored(fund)?.meta?.isArchived shouldBe false
    }

    // ---- delete and its Undo ----

    @Test
    fun `Delete returns to the list with Undo, and Undo brings the goal back with its contributions counted`() {
        seed()
        val fund = fund()
        show()
        openDetail()

        tapMenu("Delete")
        awaitRoute(Routes.GOALS)
        awaitText("Goal deleted")
        awaitText("None yet")

        tap("Undo")

        awaitText("₹55,000.00 of ₹1,00,000.00 · by Mar 2027")
        stored(fund)?.meta?.isDeleted shouldBe false
        trail(fund) shouldBe listOf(AuditAction.CREATE, AuditAction.DELETE, AuditAction.RESTORE)
    }

    @Test
    fun `leaving the list ends the Undo offer for good, also when the list is returned to`() {
        seed()
        goal()
        show()
        openDetail()
        tapMenu("Delete")
        awaitText("Goal deleted")

        // The form is pushed over the list, which stays on the back stack with its saved state.
        compose.onNodeWithContentDescription("Add goal").performClick()
        awaitText("New goal")
        back()
        awaitText("None yet")
        compose.waitForIdle()

        has("Goal deleted") shouldBe false
    }

    @Test
    fun `leaving the detail ends the Undo offer of a deleted contribution`() {
        seed()
        val fund = goal()
        contribute(fund, "Deposit", 100, ist(2026, 11, 5))
        show()
        openDetail()
        row("Deposit").performClick()
        awaitRoute(Routes.TRANSACTION_DETAIL)
        awaitText(DETAIL_MARKER)
        tap("Delete")
        awaitRoute(Routes.GOAL_DETAIL)
        awaitText("Transaction deleted")

        tap("Edit")
        awaitText("Edit goal")
        back()
        awaitRoute(Routes.GOAL_DETAIL)
        awaitText("of ₹1,00,000.00")
        compose.waitForIdle()

        has("Transaction deleted") shouldBe false
    }

    @Test
    fun `a failed Undo says so on the list and leaves the goal deleted`() {
        seed()
        val fund = goal()
        show()
        openDetail()
        tapMenu("Delete")
        awaitText("Goal deleted")
        audit.failure = IllegalStateException("secret 4242")

        tap("Undo")

        awaitText("Couldn't undo. Try again.")
        nodesSaying("4242") shouldBe 0
        stored(fund)?.meta?.isDeleted shouldBe true
    }

    // ---- not found, edit and a transaction deleted from here ----

    @Test
    fun `an unknown or malformed id pops with the fixed notice`() {
        seed()
        goal()
        show()
        compose.openMore()
        tap("Goals")
        awaitText("1 active")

        for (raw in listOf("no-such-goal", "' OR 1=1 --")) {
            compose.runOnUiThread { navController!!.navigate(goalDetail(raw)) }

            awaitText("That goal no longer exists")
            awaitRoute(Routes.GOALS)
            compose.mainClock.advanceTimeBy(11_000)
            awaitMain {
                compose.waitForIdle()
                !has("That goal no longer exists")
            }
        }
    }

    @Test
    fun `a goal deleted elsewhere while its detail is open leaves for the list with the notice`() {
        seed()
        val fund = goal()
        show()
        openDetail()
        blocking { kit.goals.delete(fund.meta.id) }

        tap("Edit")

        awaitText("That goal no longer exists")
        awaitRoute(Routes.GOALS)
    }

    @Test
    fun `Edit opens the goal's form and a saved change shows on the detail`() {
        seed()
        goal()
        show()
        openDetail()

        tap("Edit")
        awaitText("Edit goal")
        awaitMain {
            compose.waitForIdle()
            compose.onAllNodesWithText("Emergency fund").fetchSemanticsNodes().size == 1
        }
        compose.onNode(hasText("Emergency fund") and hasSetTextAction()).performTextReplacement("Rainy day")
        tap("Save")

        awaitRoute(Routes.GOAL_DETAIL)
        awaitText("Rainy day")
    }

    @Test
    fun `a contribution deleted from its own detail can be undone on the goal`() {
        seed()
        fund()
        show()
        openDetail()

        row("Index fund SIP").performClick()
        awaitRoute(Routes.TRANSACTION_DETAIL)
        awaitText(DETAIL_MARKER)
        tap("Delete")
        awaitRoute(Routes.GOAL_DETAIL)
        awaitText("Transaction deleted")
        awaitMain {
            compose.waitForIdle()
            compose.onAllNodesWithContentDescription("Saved, ₹51,000.00").fetchSemanticsNodes().isNotEmpty()
        }

        tap("Undo")

        awaitMain {
            compose.waitForIdle()
            compose.onAllNodesWithContentDescription("Saved, ₹55,000.00").fetchSemanticsNodes().isNotEmpty()
        }
        nodesSaying("Index fund SIP") shouldBe 1
    }

    @Test
    fun `a contribution gone before it is opened says the transaction no longer exists`() {
        seed()
        val fund = goal()
        val id = contribute(fund, "Deposit", 100, ist(2026, 11, 5))
        show()
        openDetail()
        blocking { kit.transactions.delete(id) }

        row("Deposit").performClick()

        awaitText("That transaction no longer exists")
        awaitRoute(Routes.GOAL_DETAIL)
    }
}
