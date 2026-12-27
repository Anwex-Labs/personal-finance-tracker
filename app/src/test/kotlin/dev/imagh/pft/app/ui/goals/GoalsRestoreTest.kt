package dev.imagh.pft.app.ui.goals

import dev.imagh.pft.app.data.QueryWorld
import dev.imagh.pft.app.data.audit.RoomAuditLog
import dev.imagh.pft.app.log.EntityAction
import dev.imagh.pft.app.log.SafeLog
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.app.testing.awaitSettled
import dev.imagh.pft.app.testing.closeWhenIdle
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.goal.Goal
import dev.imagh.pft.ledger.goal.GoalDraft
import dev.imagh.pft.money.Paise
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.time.Clock
import java.time.Instant

/**
 * The Goals list's Undo of a delete made on a goal's detail (slice G5c): [GoalsViewModel.restore] over real
 * in-memory Room.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GoalsRestoreTest {
    private val database = TestDatabase.create()
    private val audit = FailingAudit(RoomAuditLog(database.auditDao()))
    private val kit = RoomTestKit(database, auditLog = audit)
    private val world = QueryWorld(kit)

    @Before
    fun start() {
        blocking { world.start() }
        ShadowLog.clear()
    }

    @After
    fun closeDatabase() = database.closeWhenIdle()

    private fun <T> blocking(block: suspend () -> T): T = runBlocking { block() }

    private fun viewModel() =
        GoalsViewModel(kit.goalOverview, kit.goals) {
            Clock.fixed(Instant.parse("2026-12-22T06:00:00Z"), RoomTestKit.ZONE)
        }.also { awaitMain { it.state.value.loaded } }

    private fun deletedGoal(name: String = "Emergency fund"): Goal =
        blocking {
            val goal = kit.goals.create(GoalDraft(name, Paise(10_000_000), null))
            val spent = world.spend(QueryWorld.ist(2026, 11, 5), world.item(100_000))
            kit.goalLinks.link(spent.transaction.meta.id, goal.meta.id)
            kit.goals.delete(goal.meta.id)
        }

    private fun trail(goal: Goal) = blocking { kit.trailOf("goal", goal.meta.id.value) }.map { it.action }

    private fun logged() = ShadowLog.getLogs().filter { it.tag == SafeLog.TAG }.map { it.msg }

    private fun GoalsViewModel.active() = state.value.lists.active

    /** Lets a launched restore finish: the database and then the main looper. */
    private fun settle() {
        database.awaitSettled()
        awaitMain { true }
        database.awaitSettled()
        awaitMain { true }
    }

    @Test
    fun `restore brings the goal back with its contributions counted and lists it`() {
        val goal = deletedGoal()
        val vm = viewModel()
        vm.active().shouldBeEmpty()

        vm.restore(goal.meta.id.value)

        awaitMain { vm.active().isNotEmpty() }
        vm
            .active()
            .single()
            .progress.saved shouldBe Paise(100_000)
        vm.state.value.failedAction shouldBe null
        trail(goal) shouldBe listOf(AuditAction.CREATE, AuditAction.DELETE, AuditAction.RESTORE)
        logged().shouldBeEmpty()
    }

    @Test
    fun `a blank id restores and reads nothing`() {
        val goal = deletedGoal()
        val vm = viewModel()
        blocking { kit.goals.create(GoalDraft("Added meanwhile", Paise(100), null)) }

        vm.restore("")
        vm.restore("   ")
        settle()

        vm.active().shouldBeEmpty()
        trail(goal) shouldBe listOf(AuditAction.CREATE, AuditAction.DELETE)
        logged().shouldBeEmpty()
    }

    @Test
    fun `an unknown goal or a name taken since is a stale Undo that reads the truth and logs nothing`() {
        val goal = deletedGoal()
        val vm = viewModel()
        blocking { kit.goals.create(GoalDraft("Emergency fund", Paise(100), null)) }

        vm.restore(goal.meta.id.value)
        awaitMain { vm.active().size == 1 }
        vm.restore("no-such-goal")
        settle()

        vm.state.value.failedAction shouldBe null
        trail(goal) shouldBe listOf(AuditAction.CREATE, AuditAction.DELETE)
        logged().shouldBeEmpty()
    }

    @Test
    fun `a cancelled restore is rethrown, so it is neither logged nor shown as a failure`() {
        val goal = deletedGoal()
        val vm = viewModel()
        audit.failure = CancellationException("cancelled")

        vm.restore(goal.meta.id.value)
        settle()

        vm.state.value.failedAction shouldBe null
        logged().shouldBeEmpty()
    }

    @Test
    fun `an unexpected failure restores nothing, says so until shown and logs only the kind and the action`() {
        val goal = deletedGoal("Secret fund 4321")
        val vm = viewModel()
        audit.failure = IllegalStateException("Secret fund 4321")

        vm.restore(goal.meta.id.value)

        awaitMain { vm.state.value.failedAction == EntityAction.RESTORE }
        vm.active().shouldBeEmpty()
        trail(goal) shouldBe listOf(AuditAction.CREATE, AuditAction.DELETE)
        logged() shouldBe listOf("entity_action_failed kind=GOAL action=RESTORE")
        vm.failureShown()
        vm.state.value.failedAction shouldBe null
    }
}
