package dev.imagh.pft.app.ui.recurring

import dev.imagh.pft.app.log.EntityAction
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.app.testing.awaitSettled
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.recurring.OccurrenceState
import dev.imagh.pft.recurring.RecurringRule
import dev.imagh.pft.recurring.RuleStatus
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.Test
import org.robolectric.shadows.ShadowLog
import java.time.LocalDate

/**
 * What the rule detail's buttons do (slice E E4d, plan ED10, §12 Q7): pause, resume, cancel and delete through the
 * real service, how the screen is told (state read again from the database after each, never patched), how a stale
 * button and a failure land, and what a failure logs. Today is 8 Dec 2026.
 */
internal class RecurringDetailActionsTest : RecurringDetailViewModelTestBase() {
    private val dec8 = LocalDate.of(2026, 12, 8)

    private fun RecurringDetailViewModel.read() = checkNotNull(state.value.read)

    private fun RecurringDetailViewModel.act(action: DetailAction) {
        onAction(action)
        awaitMain { !state.value.working }
    }

    private fun occurrencesOf(rule: RecurringRule) = blocking { kit.occurrenceRepository.forRule(rule.meta.id) }

    // --- pause

    @Test
    fun `pause puts an active rule on hold since today, audited once, and the state is read again`() {
        val rent = rule("Rent")
        catchUpNow()
        val vm = detail(rent)
        readRuns.runs shouldBe 1

        vm.act(DetailAction.Pause)

        vm
            .read()
            .detail.rule.status shouldBe RuleStatus.PAUSED
        vm
            .read()
            .detail.rule.statusSince shouldBe dec8
        vm.read().detail.nextDue shouldBe null
        readRuns.runs shouldBe 2
        trail(rent.meta.id) shouldBe listOf(AuditAction.CREATE, AuditAction.UPDATE)
    }

    @Test
    fun `a paused rule generates nothing while the clock moves on, and its waiting date stays`() {
        val rent = rule("Rent")
        catchUpNow()
        val vm = detail(rent)
        vm.act(DetailAction.Pause)

        moveTo(LocalDate.of(2027, 2, 8))
        catchUpNow()

        occurrencesOf(rent).map { it.dueDate to it.state } shouldBe
            listOf(LocalDate.of(2026, 12, 1) to OccurrenceState.PENDING)
    }

    // --- resume

    @Test
    fun `resume after the clock moved two months shows the two dates inside the pause as skipped`() {
        val rent = rule("Rent")
        catchUpNow()
        val vm = detail(rent)
        vm.act(DetailAction.Pause)
        moveTo(LocalDate.of(2027, 2, 8))

        vm.act(DetailAction.Resume)

        vm
            .read()
            .detail.rule.status shouldBe RuleStatus.ACTIVE
        vm
            .read()
            .detail.rule.statusSince shouldBe null
        vm
            .read()
            .detail.recent
            .map { it.dueDate to it.state } shouldBe
            listOf(
                LocalDate.of(2027, 2, 1) to OccurrenceState.SKIPPED,
                LocalDate.of(2027, 1, 1) to OccurrenceState.SKIPPED,
                LocalDate.of(2026, 12, 1) to OccurrenceState.PENDING,
            )
        vm.read().detail.nextDue shouldBe LocalDate.of(2027, 3, 1)
    }

    @Test
    fun `a cancelled rule can be resumed, and cancelling a paused rule keeps the day it was paused`() {
        val rent = rule("Rent")
        val vm = detail(rent)
        vm.act(DetailAction.Pause)
        moveTo(LocalDate.of(2026, 12, 20))

        vm.act(DetailAction.Cancel)

        vm
            .read()
            .detail.rule.status shouldBe RuleStatus.CANCELLED
        vm
            .read()
            .detail.rule.statusSince shouldBe dec8

        vm.act(DetailAction.Resume)

        vm
            .read()
            .detail.rule.status shouldBe RuleStatus.ACTIVE
    }

    // --- cancel

    @Test
    fun `cancel stops an active rule since today`() {
        val rent = rule("Rent")
        val vm = detail(rent)

        vm.act(DetailAction.Cancel)

        vm
            .read()
            .detail.rule.status shouldBe RuleStatus.CANCELLED
        vm
            .read()
            .detail.rule.statusSince shouldBe dec8
        vm.read().detail.nextDue shouldBe null
    }

    // --- delete

    @Test
    fun `delete tombstones the rule, audits it and ends the detail with the deleted outcome`() {
        val rent = rule("Rent")
        val vm = detail(rent)

        vm.act(DetailAction.Delete)

        vm.state.value.outcome shouldBe DetailOutcome.Deleted(rent.meta.id)
        blocking { kit.recurring.get(rent.meta.id) } shouldBe null
        trail(rent.meta.id) shouldBe listOf(AuditAction.CREATE, AuditAction.DELETE)
    }

    @Test
    fun `after the detail has ended, a button does nothing`() {
        val rent = rule("Rent")
        val vm = detail(rent)
        vm.act(DetailAction.Delete)
        val written = audit.written

        vm.onAction(DetailAction.Cancel)
        vm.onAction(DetailAction.Pause)
        database.awaitSettled()
        awaitMain { true }

        audit.written shouldBe written
        vm.state.value.outcome shouldBe DetailOutcome.Deleted(rent.meta.id)
        vm.state.value.failedAction shouldBe null
    }

    // --- one at a time

    @Test
    fun `a second tap while one is in flight is ignored`() {
        val rent = rule("Rent")
        val vm = detail(rent)

        vm.onAction(DetailAction.Pause)
        vm.onAction(DetailAction.Resume)
        awaitMain { !vm.state.value.working }
        // Let everything that was launched finish, so a second action that was not ignored would have run.
        database.awaitSettled()
        awaitMain { true }

        // Had the second one run, the rule would be active again.
        vm
            .read()
            .detail.rule.status shouldBe RuleStatus.PAUSED
    }

    @Test
    fun `a button tapped before the first read has finished is ignored`() {
        val rent = rule("Rent")
        val written = audit.written
        val vm = RecurringDetailViewModel(rent.meta.id.value, reads, kit.recurring, kit.recurringCatchUp, clock)

        vm.onAction(DetailAction.Pause)
        awaitMain { vm.state.value.loaded }
        database.awaitSettled()
        awaitMain { true }

        vm
            .read()
            .detail.rule.status shouldBe RuleStatus.ACTIVE
        audit.written shouldBe written
    }

    // --- refusals

    @Test
    fun `pausing a rule cancelled elsewhere shows the truth, writes nothing, shows no failure, logs nothing`() {
        val rent = rule("Rent")
        val vm = detail(rent)
        blocking { kit.recurring.cancel(rent.meta.id, today) }
        val written = audit.written
        ShadowLog.clear()

        vm.act(DetailAction.Pause)

        vm
            .read()
            .detail.rule.status shouldBe RuleStatus.CANCELLED
        vm.state.value.failedAction shouldBe null
        audit.written shouldBe written
        logged().shouldBeEmpty()
    }

    @Test
    fun `a button on a rule deleted elsewhere ends in not found, writes nothing and logs nothing`() {
        val rent = rule("Rent")
        val vm = detail(rent)
        blocking { kit.recurring.delete(rent.meta.id) }
        val written = audit.written
        ShadowLog.clear()

        vm.act(DetailAction.Pause)

        vm.state.value.outcome shouldBe DetailOutcome.NotFound
        vm.state.value.failedAction shouldBe null
        audit.written shouldBe written
        logged().shouldBeEmpty()
    }

    // --- failures

    @Test
    fun `an unexpected failure changes nothing, shows the fixed failure, logs the codes only and a retry works`() {
        val rent = rule("Rent")
        val vm = detail(rent)
        val written = audit.written
        audit.failure = IllegalStateException("secret detail Rent 24310 HDFC")
        ShadowLog.clear()

        vm.act(DetailAction.Pause)

        vm.state.value.failedAction shouldBe EntityAction.PAUSE
        vm.state.value.working shouldBe false
        vm
            .read()
            .detail.rule.status shouldBe RuleStatus.ACTIVE
        audit.written shouldBe written
        logged() shouldBe listOf("entity_action_failed kind=RECURRING_RULE action=PAUSE")
        ShadowLog.getLogs().none { "Rent" in it.msg || "secret" in it.msg || "24310" in it.msg } shouldBe true

        audit.failure = null
        vm.failureShown()
        vm.state.value.failedAction shouldBe null
        vm.act(DetailAction.Pause)

        vm
            .read()
            .detail.rule.status shouldBe RuleStatus.PAUSED
        trail(rent.meta.id) shouldBe listOf(AuditAction.CREATE, AuditAction.UPDATE)
    }

    @Test
    fun `each action reports its own code when it fails`() {
        val cases =
            listOf(
                Triple(DetailAction.Pause, EntityAction.PAUSE, ::activeRule),
                Triple(DetailAction.Cancel, EntityAction.CANCEL, ::activeRule),
                Triple(DetailAction.Delete, EntityAction.DELETE, ::activeRule),
                Triple(DetailAction.Resume, EntityAction.RESUME, ::pausedRule),
            )
        for ((index, case) in cases.withIndex()) {
            val (action, code, makeRule) = case
            val vm = detail(makeRule("Rule $index"))
            audit.failure = IllegalStateException("boom")
            ShadowLog.clear()

            vm.act(action)

            vm.state.value.failedAction shouldBe code
            vm.state.value.outcome shouldBe null
            logged() shouldBe listOf("entity_action_failed kind=RECURRING_RULE action=${code.name}")
            audit.failure = null
        }
    }

    private fun activeRule(name: String): RecurringRule = rule(name)

    private fun pausedRule(name: String): RecurringRule =
        rule(name).also {
            blocking { kit.recurring.pause(it.meta.id, today) }
        }
}
