package dev.imagh.pft.app.ui.loans

import dev.imagh.pft.app.log.EntityAction
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.app.testing.awaitSettled
import dev.imagh.pft.app.ui.recurring.SheetChange
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.transaction.TxnState
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.OccurrenceState
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.loan.EmiSchedule
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.Test
import java.time.LocalDate

/**
 * [LoanDetailViewModel]'s reads, its next EMI (confirm early and skip through the recurring confirm sheet) and its
 * not-found outcome (slice F6c, plan FD8, FD11, FD13), over real in-memory Room through the production wiring. The
 * actions on the loan are in [LoanDetailActionsTest]. Today is 8 Dec 2026.
 */
internal class LoanDetailViewModelTest : LoanDetailViewModelTestBase() {
    private val jan5 = LocalDate.of(2027, 1, 5)
    private val feb5 = LocalDate.of(2027, 2, 5)

    private fun LoanDetailViewModel.read() = checkNotNull(state.value.read)

    private fun LoanDetailViewModel.openSheetAndWait(date: LocalDate) {
        openSheet(date)
        awaitMain { state.value.sheet != null }
    }

    // --- reading

    @Test
    fun `it reads the loan, its progress, its schedule with the next date and the names, in one transaction`() {
        val loan = loan(first = LocalDate.of(2026, 1, 5), before = 3, tenure = 24)

        val vm = detail(loan)

        val read = vm.read()
        read.detail.loan.displayName shouldBe "Home loan"
        read.detail.progress.paidCount shouldBe 3
        read.detail.progress.leftCount shouldBe 21
        read.schedule!!.rule.maxCount shouldBe 21
        read.schedule!!.nextDue shouldBe jan5
        read.names.accounts[world.bank.meta.id] shouldBe "HDFC"
        read.canSetUpSchedule shouldBe false
        vm.state.value.today shouldBe today
        vm.state.value.zone shouldBe zone
        vm.state.value.outcome shouldBe null
        readRuns.runs shouldBe 1
    }

    @Test
    fun `the EMIs a schedule added are listed newest first as entries with their lines, and counted as paid`() {
        val loan = loan(first = LocalDate.of(2026, 10, 5), schedule = EmiSchedule(world.bank.meta.id, RuleMode.AUTO))
        catchUpNow()

        val read = detail(loan).read()

        read.emis.map {
            it.transaction.occurredAt
                .atZone(zone)
                .toLocalDate()
        } shouldBe
            listOf(LocalDate.of(2026, 12, 5), LocalDate.of(2026, 11, 5), LocalDate.of(2026, 10, 5))
        read.emis.all { it.transaction.loanId == loan.meta.id && it.lines.size == 1 } shouldBe true
        read.detail.emiCount shouldBe 3
        read.detail.progress.paidCount shouldBe 3
    }

    @Test
    fun `a loan with no schedule reads no schedule and offers to set one up`() {
        val loan = loan(schedule = null)

        val read = detail(loan).read()

        read.schedule shouldBe null
        read.canSetUpSchedule shouldBe true
    }

    @Test
    fun `a closed loan offers no set up`() {
        val closed = loan(schedule = null)
        blocking { kit.loanSchedules.close(closed.meta.id, today) }

        detail(closed).read().canSetUpSchedule shouldBe false
    }

    // --- not found

    @Test
    fun `an id that names no live loan ends in not found, and a blank one reads nothing`() {
        val gone = loan()
        blocking { kit.loanSchedules.delete(gone.meta.id) }

        for (raw in listOf("no-such-loan", "l' OR '1'='1", gone.meta.id.value)) {
            val vm = detail(raw)
            vm.state.value.outcome shouldBe LoanDetailOutcome.NotFound
            vm.state.value.read shouldBe null
        }

        val before = readRuns.runs
        for (raw in listOf(null, "", "  ")) {
            detail(raw).state.value.outcome shouldBe LoanDetailOutcome.NotFound
        }
        readRuns.runs shouldBe before
        logged().shouldBeEmpty()
    }

    @Test
    fun `a loan deleted while its detail is open ends in not found on the next read`() {
        val loan = loan()
        val vm = detail(loan)
        blocking { kit.loanSchedules.delete(loan.meta.id) }

        vm.onResume()
        vm.onResume()
        awaitMain { vm.state.value.outcome != null }

        vm.state.value.outcome shouldBe LoanDetailOutcome.NotFound
    }

    // --- the history (F6d, plan FD14)

    @Test
    fun `the read carries the loan's own audit rows and the names of who wrote them, and follows a close`() {
        val loan = loan()
        loan()
        val vm = detail(loan)

        vm
            .read()
            .history!!
            .entries
            .map { it.action } shouldBe listOf(AuditAction.CREATE)
        vm
            .read()
            .history!!
            .entries
            .map { it.entityId }
            .toSet() shouldBe setOf(loan.meta.id.value)
        vm
            .read()
            .history!!
            .names.users.values
            .single() shouldBe "Akash"

        vm.onAction(LoanAction.Close)
        awaitMain {
            !vm.state.value.working &&
                vm
                    .read()
                    .detail.loan.isClosed
        }

        vm
            .read()
            .history!!
            .entries
            .map { it.action } shouldBe listOf(AuditAction.CREATE, AuditAction.UPDATE)
        vm
            .read()
            .history!!
            .entries
            .map { it.entityId }
            .toSet() shouldBe setOf(loan.meta.id.value)
        // One on opening and one after the close, so the history follows every read.
        historyReads.loanReads shouldBe 2
    }

    @Test
    fun `an id that names no live loan, a deleted one or a blank one reads no history`() {
        val gone = loan()
        blocking { kit.loanSchedules.delete(gone.meta.id) }

        for (raw in listOf("no-such-loan", "l' OR '1'='1", gone.meta.id.value, null, "", "  ")) {
            detail(raw).state.value.outcome shouldBe LoanDetailOutcome.NotFound
        }

        historyReads.loanReads shouldBe 0
    }

    // --- reading again

    @Test
    fun `the first resume after creation does not read again and the next ones do`() {
        val loan = loan()
        val vm = detail(loan)
        val afterCreation = readRuns.runs

        vm.onResume()
        database.awaitSettled()
        readRuns.runs shouldBe afterCreation

        vm.onResume()
        awaitMain { readRuns.runs == afterCreation + 1 }
    }

    // --- the next EMI

    @Test
    fun `confirming the next EMI early adds a verified linked EMI and the list, the meter and next date follow`() {
        val loan = loan()
        val vm = detail(loan)
        vm
            .read()
            .detail.progress.paidCount shouldBe 0
        vm.read().schedule!!.nextDue shouldBe jan5

        vm.openSheetAndWait(jan5)
        vm.state.value.sheet!!
            .name shouldBe "Home loan"
        vm.state.value.sheet!!
            .dueDate shouldBe jan5
        vm.sheetDriver.confirm()
        awaitMain {
            vm.state.value.sheet == null &&
                vm.state.value.read
                    ?.emis
                    ?.isNotEmpty() == true
        }

        val read = vm.read()
        val emi = read.emis.single().transaction
        emi.loanId shouldBe loan.meta.id
        emi.state shouldBe TxnState.VERIFIED
        emi.amount shouldBe Paise(2_500_000)
        read.detail.progress.paidCount shouldBe 1
        read.detail.progress.progressBps shouldBe 833
        read.schedule!!.nextDue shouldBe feb5
        vm.state.value.failedAction shouldBe null
        logged().shouldBeEmpty()
    }

    @Test
    fun `an amount and a day changed on the sheet are the EMI's`() {
        val loan = loan()
        val vm = detail(loan)
        vm.openSheetAndWait(jan5)

        vm.sheetDriver.change(SheetChange.Amount("26,000"))
        vm.sheetDriver.change(SheetChange.Day(LocalDate.of(2027, 1, 3)))
        vm.sheetDriver.confirm()
        awaitMain {
            vm.state.value.read
                ?.emis
                ?.isNotEmpty() == true
        }

        vm
            .read()
            .emis
            .single()
            .transaction.amount shouldBe Paise(2_600_000)
        vm
            .read()
            .detail.progress.paidCount shouldBe 1
    }

    @Test
    fun `skipping the next EMI adds no transaction, moves the next date on and leaves the progress alone`() {
        val loan = loan()
        val vm = detail(loan)
        vm.openSheetAndWait(jan5)

        vm.sheetDriver.skip()
        awaitMain {
            vm.state.value.sheet == null &&
                vm.state.value.read
                    ?.schedule
                    ?.nextDue == feb5
        }

        val read = vm.read()
        read.emis shouldBe emptyList()
        read.detail.progress.paidCount shouldBe 0
        blocking {
            kit.occurrenceRepository.forRule(
                read.schedule!!
                    .rule.meta.id,
            )
        }.map { it.dueDate to it.state } shouldBe listOf(jan5 to OccurrenceState.SKIPPED)
    }

    @Test
    fun `only the schedule's next date opens the sheet`() {
        val loan = loan()
        val vm = detail(loan)

        vm.openSheet(feb5)
        vm.openSheet(LocalDate.of(2026, 12, 5))
        vm.openSheet(today)
        database.awaitSettled()

        vm.state.value.sheet shouldBe null
    }

    @Test
    fun `a loan with no schedule has no next EMI to open`() {
        val vm = detail(loan(schedule = null))

        vm.openSheet(jan5)
        database.awaitSettled()

        vm.state.value.sheet shouldBe null
    }

    // --- a loan deleted behind an open sheet

    @Test
    fun `confirming on a loan deleted from elsewhere closes the sheet, writes nothing and ends in not found`() {
        val loan = loan()
        val vm = detail(loan)
        vm.openSheetAndWait(jan5)
        blocking { kit.loanSchedules.delete(loan.meta.id) }

        vm.sheetDriver.confirm()
        awaitMain { vm.state.value.outcome != null }

        vm.state.value.outcome shouldBe LoanDetailOutcome.NotFound
        vm.state.value.sheet shouldBe null
        vm.state.value.failedAction shouldBe null
        blocking { kit.loanOverview.detail(loan.meta.id) } shouldBe null
        blocking { kit.transactionRepository.linkedToLoan(loan.meta.id) } shouldBe emptyList()
        logged().shouldBeEmpty()
    }

    @Test
    fun `confirming on a loan deleted behind its schedule's back fails, writes nothing and logs no loan data`() {
        val loan = loan()
        val vm = detail(loan)
        vm.openSheetAndWait(jan5)
        // Only a bug could do this (the app deletes through LoanScheduleService); the ledger still refuses the link.
        blocking { kit.loans.delete(loan.meta.id) }

        vm.sheetDriver.confirm()
        awaitMain { vm.state.value.failedAction != null }

        vm.state.value.failedAction shouldBe EntityAction.CONFIRM
        vm.state.value.sheet!!
            .working shouldBe false
        blocking { kit.transactionRepository.linkedToLoan(loan.meta.id) } shouldBe emptyList()
        logged() shouldBe listOf("entity_action_failed kind=RECURRING_RULE action=CONFIRM")
    }
}
