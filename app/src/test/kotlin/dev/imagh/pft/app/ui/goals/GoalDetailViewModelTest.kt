package dev.imagh.pft.app.ui.goals

import dev.imagh.pft.app.data.QueryWorld
import dev.imagh.pft.app.log.EntityAction
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.app.testing.awaitSettled
import dev.imagh.pft.app.ui.transactions.UndoNotice
import dev.imagh.pft.ledger.account.AccountDraft
import dev.imagh.pft.ledger.account.AccountType
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.money.Paise
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CancellationException
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

/** [GoalDetailViewModel] over real in-memory Room (slice G5c): what it reads, when, and what the user can do. */
internal class GoalDetailViewModelTest : GoalDetailViewModelTestBase() {
    private fun GoalDetailViewModel.read() = checkNotNull(state.value.read)

    private fun GoalDetailViewModel.archived() =
        state.value.read
            ?.detail
            ?.goal
            ?.meta
            ?.isArchived

    /** Acts and waits for the action and the read after it. */
    private fun GoalDetailViewModel.act(action: GoalAction) {
        onAction(action)
        awaitMain { !state.value.working }
        database.awaitSettled()
    }

    // ---- what it reads ----

    @Test
    fun `it reads the goal and its contributions on construction`() {
        val fund = goal(before = 40_000)
        val spent = contribute(fund, rupees = 15_000)

        val vm = detail(fund)

        vm
            .read()
            .detail.goal.name shouldBe "Emergency fund"
        vm
            .read()
            .detail.progress.saved shouldBe Paise(5_500_000)
        vm.read().contributions.size shouldBe 1
        vm
            .read()
            .detail.contributions
            .single()
            .meta.id shouldBe spent.transaction.meta.id
        vm.state.value.zone shouldBe zone
        vm.state.value.outcome shouldBe null
        vm.state.value.working shouldBe false
        logged().shouldBeEmpty()
    }

    @Test
    fun `progress is worked out for the day of the injected clock in its zone, asked again on each read`() {
        val fund = goal(by = LocalDate.of(2027, 3, 31))
        now = java.time.Instant.parse("2026-12-31T23:00:00Z")
        zone = ZoneOffset.UTC

        val vm = detail(fund)
        vm
            .read()
            .detail.progress.monthsLeft shouldBe 4

        zone = ZoneOffset.ofHours(2)
        vm.onResume()
        vm.onResume()

        awaitMain {
            vm
                .read()
                .detail.progress.monthsLeft == 3
        }
        vm.state.value.zone shouldBe ZoneOffset.ofHours(2)
    }

    @Test
    fun `the day the read was made for is published with it`() {
        now = java.time.Instant.parse("2026-12-31T23:00:00Z")
        zone = ZoneOffset.UTC
        val vm = detail(goal())
        vm.state.value.today shouldBe LocalDate.of(2026, 12, 31)

        zone = ZoneOffset.ofHours(2)
        vm.onResume()
        vm.onResume()

        awaitMain { vm.state.value.today == LocalDate.of(2027, 1, 1) }
    }

    @Test
    fun `an id that names no live goal ends in not found`() {
        val gone = goal("Gone")
        blocking { kit.goals.delete(gone.meta.id) }

        listOf(null, "", "   ", "no-such-goal", "' OR 1=1 --", gone.meta.id.value).forEach { id ->
            val vm = detail(id)

            vm.state.value.outcome shouldBe GoalDetailOutcome.NotFound
            vm.state.value.read shouldBe null
        }
        logged().shouldBeEmpty()
    }

    @Test
    fun `a missing or blank id reads nothing`() {
        listOf(null, "", "   ").forEach { detail(it) }

        readRuns.runs shouldBe 0
    }

    @Test
    fun `an archived goal has a detail`() {
        val fund = goal()
        blocking { kit.goals.archive(fund.meta.id) }

        val vm = detail(fund)

        vm.archived() shouldBe true
        vm.state.value.outcome shouldBe null
    }

    @Test
    fun `the first resume after creation reads nothing and the next one does`() {
        val fund = goal()
        val vm = detail(fund)
        contribute(fund)
        readRuns.runs shouldBe 1

        vm.onResume()
        database.awaitSettled()
        awaitMain { true }
        readRuns.runs shouldBe 1

        vm.onResume()
        awaitMain { vm.read().contributions.size == 1 }
        readRuns.runs shouldBe 2
    }

    @Test
    fun `a goal deleted while its detail is open ends in not found on the next read`() {
        val fund = goal()
        val vm = detail(fund)
        blocking { kit.goals.delete(fund.meta.id) }

        vm.onResume()
        vm.onResume()

        awaitMain { vm.state.value.outcome == GoalDetailOutcome.NotFound }
    }

    // ---- archive and unarchive ----

    @Test
    fun `archive and unarchive write through, keep the screen and read the database again`() {
        val fund = goal()
        val vm = detail(fund)
        // Added behind the screen's back: only a fresh read, not a patched state, shows it.
        contribute(fund)

        vm.act(GoalAction.Archive)

        vm.archived() shouldBe true
        vm.read().contributions.size shouldBe 1
        vm.state.value.outcome shouldBe null
        stored(fund)?.meta?.isArchived shouldBe true

        vm.act(GoalAction.Unarchive)

        vm.archived() shouldBe false
        stored(fund)?.meta?.isArchived shouldBe false
        goalTrail(fund) shouldBe listOf(AuditAction.CREATE, AuditAction.ARCHIVE, AuditAction.UNARCHIVE)
        logged().shouldBeEmpty()
    }

    @Test
    fun `a second action while one is in flight is ignored`() {
        val fund = goal()
        val vm = detail(fund)

        vm.onAction(GoalAction.Archive)
        vm.state.value.working shouldBe true
        vm.onAction(GoalAction.Delete)
        awaitMain { !vm.state.value.working }
        database.awaitSettled()
        awaitMain { true }

        vm.state.value.outcome shouldBe null
        goalTrail(fund) shouldBe listOf(AuditAction.CREATE, AuditAction.ARCHIVE)
    }

    @Test
    fun `an action before the first read has finished is ignored`() {
        val fund = goal()
        val vm = unloadedDetail(fund.meta.id.value)
        vm.state.value.loaded shouldBe false

        vm.onAction(GoalAction.Delete)
        vm.state.value.working shouldBe false
        awaitMain { vm.state.value.loaded }
        database.awaitSettled()

        goalTrail(fund) shouldBe listOf(AuditAction.CREATE)
    }

    // ---- delete ----

    @Test
    fun `delete tombstones the goal, keeps its contributions linked and ends with the deleted id`() {
        val fund = goal()
        val spent = contribute(fund)
        val vm = detail(fund)

        vm.onAction(GoalAction.Delete)
        awaitMain { vm.state.value.outcome != null }

        vm.state.value.outcome shouldBe GoalDetailOutcome.Deleted(fund.meta.id)
        vm.state.value.working shouldBe false
        stored(fund)?.meta?.isDeleted shouldBe true
        blocking { kit.transactions.get(spent.transaction.meta.id) }?.transaction?.goalId shouldBe fund.meta.id
        goalTrail(fund) shouldBe listOf(AuditAction.CREATE, AuditAction.DELETE)
        logged().shouldBeEmpty()
    }

    @Test
    fun `once deleted, later actions are ignored and a later read does not replace the outcome`() {
        val fund = goal()
        val vm = detail(fund)
        vm.onAction(GoalAction.Delete)
        awaitMain { vm.state.value.outcome != null }

        vm.onAction(GoalAction.Archive)
        vm.state.value.working shouldBe false
        vm.onResume()
        vm.onResume()
        awaitMain { vm.state.value.read == null }

        vm.state.value.outcome shouldBe GoalDetailOutcome.Deleted(fund.meta.id)
    }

    // ---- refusals and failures ----

    @Test
    fun `an action on a goal deleted elsewhere writes nothing, logs nothing and ends in not found`() {
        val fund = goal()
        val vm = detail(fund)
        blocking { kit.goals.delete(fund.meta.id) }

        vm.onAction(GoalAction.Archive)
        awaitMain { vm.state.value.outcome != null }

        vm.state.value.outcome shouldBe GoalDetailOutcome.NotFound
        vm.state.value.failedAction shouldBe null
        goalTrail(fund) shouldBe listOf(AuditAction.CREATE, AuditAction.DELETE)
        logged().shouldBeEmpty()
    }

    @Test
    fun `an unexpected failure writes nothing, keeps the screen and logs only the kind and the action`() {
        val fund = goal("Secret fund 4321", before = 40_000)
        val vm = detail(fund)

        failing(vm, GoalAction.Archive, EntityAction.ARCHIVE)
        failing(vm, GoalAction.Delete, EntityAction.DELETE)
        vm.act(GoalAction.Archive)
        failing(vm, GoalAction.Unarchive, EntityAction.UNARCHIVE)

        goalTrail(fund) shouldBe listOf(AuditAction.CREATE, AuditAction.ARCHIVE)
        logged() shouldBe
            listOf(
                "entity_action_failed kind=GOAL action=ARCHIVE",
                "entity_action_failed kind=GOAL action=DELETE",
                "entity_action_failed kind=GOAL action=UNARCHIVE",
            )
    }

    private fun failing(
        vm: GoalDetailViewModel,
        action: GoalAction,
        reported: EntityAction,
    ) {
        val before = vm.read()
        audit.failure = IllegalStateException("Secret fund 4321 40000")

        vm.act(action)

        audit.failure = null
        vm.state.value.failedAction shouldBe reported
        vm.state.value.working shouldBe false
        vm.state.value.outcome shouldBe null
        vm.read() shouldBe before
        vm.failureShown()
        vm.state.value.failedAction shouldBe null
    }

    @Test
    fun `a cancelled action is rethrown, so it is neither logged nor shown as a failure`() {
        val fund = goal()
        val vm = detail(fund)
        audit.failure = CancellationException("cancelled")

        vm.onAction(GoalAction.Archive)
        database.awaitSettled()
        awaitMain { true }

        vm.state.value.failedAction shouldBe null
        logged().shouldBeEmpty()
    }

    // ---- Undo of a transaction deleted from its detail ----

    @Test
    fun `undo restores a deleted contribution and reads it back`() {
        val fund = goal()
        val spent = contribute(fund, rupees = 1_000)
        val vm = detail(fund)
        blocking { kit.transactions.delete(spent.transaction.meta.id) }
        vm.onResume()
        vm.onResume()
        awaitMain { vm.read().contributions.isEmpty() }

        vm.restore(spent.transaction.meta.id.value)

        awaitMain { vm.read().contributions.size == 1 }
        vm
            .read()
            .detail.progress.saved shouldBe Paise(100_000)
        vm.state.value.notice shouldBe null
    }

    @Test
    fun `a refused undo says so until shown and restores nothing`() {
        val fund = goal()
        val spare = blocking { kit.accounts.create(AccountDraft("Spare", AccountType.BANK, Paise.ZERO)) }
        val spent =
            blocking {
                world
                    .spend(QueryWorld.ist(2026, 11, 5), world.item(100_000), account = spare)
                    .also { link(it.transaction.meta.id, fund) }
            }
        val vm = detail(fund)
        blocking {
            kit.transactions.delete(spent.transaction.meta.id)
            kit.accounts.delete(spare.meta.id)
        }

        vm.restore(spent.transaction.meta.id.value)

        awaitMain { vm.state.value.notice == UndoNotice.REFUSED }
        awaitMain { vm.read().contributions.isEmpty() }
        vm.noticeShown()
        vm.state.value.notice shouldBe null
        logged().shouldBeEmpty()
    }
}
