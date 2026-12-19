package dev.imagh.pft.app.ui.loans

import dev.imagh.pft.app.log.EntityAction
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.app.testing.awaitSettled
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.recurring.OccurrenceState
import dev.imagh.pft.recurring.RuleStatus
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.Test
import org.robolectric.shadows.ShadowLog
import java.time.LocalDate

/**
 * What [LoanDetailViewModel.onAction] does to a loan (slice F6c, plan FD3, FD11, FD13): close, reopen and delete go
 * through `LoanScheduleService` so the schedule follows, each is one write at a time, a stale button is read as a
 * stale screen and an unexpected failure is a fixed message and an enum-only log line. Over real in-memory Room.
 * Today is 8 Dec 2026.
 */
internal class LoanDetailActionsTest : LoanDetailViewModelTestBase() {
    private fun LoanDetailViewModel.act(action: LoanAction) {
        onAction(action)
        awaitMain { !state.value.working }
    }

    // --- close and reopen

    @Test
    fun `closing a loan closes it, cancels its schedule since today and shows it closed with no next EMI`() {
        val loan = loan()
        val vm = detail(loan)

        vm.act(LoanAction.Close)

        val read = checkNotNull(vm.state.value.read)
        read.detail.loan.closedOn shouldBe today
        read.schedule!!.rule.status shouldBe RuleStatus.CANCELLED
        read.schedule!!.nextDue shouldBe null
        read.canSetUpSchedule shouldBe false
        ruleOf(loan)!!.status shouldBe RuleStatus.CANCELLED
        loanTrail(loan) shouldBe listOf(AuditAction.CREATE, AuditAction.UPDATE)
        logged().shouldBeEmpty()
    }

    @Test
    fun `reopening a closed loan opens it, resumes its schedule and records the closed dates as skipped`() {
        val loan = loan(first = LocalDate.of(2026, 12, 5))
        val vm = detail(loan)
        vm.act(LoanAction.Close)
        moveTo(LocalDate.of(2027, 2, 10))

        vm.act(LoanAction.Reopen)

        val read = checkNotNull(vm.state.value.read)
        read.detail.loan.closedOn shouldBe null
        read.schedule!!.rule.status shouldBe RuleStatus.ACTIVE
        read.schedule!!.nextDue shouldBe LocalDate.of(2027, 3, 5)
        val rule = ruleOf(loan)!!
        blocking { kit.occurrenceRepository.forRule(rule.meta.id) }
            .filter { it.state == OccurrenceState.SKIPPED }
            .map { it.dueDate }
            .sorted() shouldBe listOf(LocalDate.of(2027, 1, 5), LocalDate.of(2027, 2, 5))
        loanTrail(loan) shouldBe listOf(AuditAction.CREATE, AuditAction.UPDATE, AuditAction.UPDATE)
    }

    @Test
    fun `a loan with no schedule closes and reopens`() {
        val loan = loan(schedule = null)
        val vm = detail(loan)

        vm.act(LoanAction.Close)
        checkNotNull(vm.state.value.read).detail.loan.isClosed shouldBe true
        vm.act(LoanAction.Reopen)

        checkNotNull(vm.state.value.read).detail.loan.isClosed shouldBe false
    }

    // --- delete

    @Test
    fun `deleting a loan deletes it and its schedule and ends the detail naming the loan for Undo`() {
        val loan = loan()
        val vm = detail(loan)

        vm.act(LoanAction.Delete)

        vm.state.value.outcome shouldBe LoanDetailOutcome.Deleted(loan.meta.id)
        blocking { kit.loanOverview.detail(loan.meta.id) } shouldBe null
        ruleOf(loan) shouldBe null
        blocking { kit.emiRules.ofLoan(loan.meta.id) }.single().meta.isDeleted shouldBe true
        loanTrail(loan) shouldBe listOf(AuditAction.CREATE, AuditAction.DELETE)
        logged().shouldBeEmpty()
    }

    @Test
    fun `once the detail has ended no action is taken`() {
        val loan = loan()
        val vm = detail(loan)
        vm.act(LoanAction.Delete)

        vm.onAction(LoanAction.Reopen)
        vm.onAction(LoanAction.Close)
        database.awaitSettled()

        loanTrail(loan) shouldBe listOf(AuditAction.CREATE, AuditAction.DELETE)
    }

    // --- one at a time

    @Test
    fun `a second action while one is in flight is ignored`() {
        val loan = loan()
        val vm = detail(loan)

        vm.onAction(LoanAction.Close)
        vm.onAction(LoanAction.Reopen)
        awaitMain { !vm.state.value.working }
        database.awaitSettled()

        checkNotNull(vm.state.value.read).detail.loan.isClosed shouldBe true
        loanTrail(loan) shouldBe listOf(AuditAction.CREATE, AuditAction.UPDATE)
    }

    @Test
    fun `an action is ignored before the first read and for a blank id`() {
        val vm = detail("  ")

        vm.onAction(LoanAction.Delete)
        database.awaitSettled()

        vm.state.value.working shouldBe false
        vm.state.value.outcome shouldBe LoanDetailOutcome.NotFound
    }

    // --- a stale button

    @Test
    fun `an action on a loan deleted from elsewhere is a stale screen, not an error`() {
        val loan = loan()
        val vm = detail(loan)
        blocking { kit.loanSchedules.delete(loan.meta.id) }

        vm.act(LoanAction.Close)

        vm.state.value.outcome shouldBe LoanDetailOutcome.NotFound
        vm.state.value.failedAction shouldBe null
        logged().shouldBeEmpty()
    }

    // --- unexpected failure

    @Test
    fun `a failing write keeps the screen, says which action failed, logs only enums and a retry works`() {
        val loan = loan()
        val vm = detail(loan)
        audit.failure = IllegalStateException("secret detail Home loan 25000 HDFC 1234")
        ShadowLog.clear()

        vm.act(LoanAction.Close)

        vm.state.value.failedAction shouldBe EntityAction.CLOSE
        vm.state.value.working shouldBe false
        vm.state.value.outcome shouldBe null
        checkNotNull(vm.state.value.read).detail.loan.isClosed shouldBe false
        loanTrail(loan) shouldBe listOf(AuditAction.CREATE)
        logged() shouldBe listOf("entity_action_failed kind=LOAN action=CLOSE")

        vm.failureShown()
        vm.state.value.failedAction shouldBe null
        audit.failure = null
        vm.act(LoanAction.Close)
        checkNotNull(vm.state.value.read).detail.loan.isClosed shouldBe true
    }

    @Test
    fun `each action's failure is logged under its own code`() {
        val loan = loan()
        val vm = detail(loan)
        vm.act(LoanAction.Close)
        audit.failure = IllegalStateException("disk")
        ShadowLog.clear()

        vm.act(LoanAction.Reopen)
        vm.state.value.failedAction shouldBe EntityAction.REOPEN
        vm.failureShown()
        vm.act(LoanAction.Delete)
        vm.state.value.failedAction shouldBe EntityAction.DELETE

        logged() shouldBe
            listOf(
                "entity_action_failed kind=LOAN action=REOPEN",
                "entity_action_failed kind=LOAN action=DELETE",
            )
    }
}
