package dev.imagh.pft.app.ui.loans

import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.app.ui.common.FieldError
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.loan.Loan
import dev.imagh.pft.ledger.loan.LoanDraft
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.OccurrenceState
import dev.imagh.pft.recurring.RuleKind
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.loan.EmiSchedule
import io.kotest.matchers.shouldBe
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.time.Instant
import java.time.LocalDate

/**
 * [LoanEditViewModel] giving an existing loan an EMI schedule, and holding an edit's tenure above the EMIs the schedule
 * starts after (slice F6c, plan FD11, FD13), over real in-memory Room through the production wiring. The rest of the
 * form is `LoanEditViewModelTest`'s and the pure rules are `LoanEditRulesTest`'s and `LoanSchedulePreviewTest`'s.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
internal class LoanEditScheduleTest : LoanEditViewModelTestBase() {
    /** A loan with no schedule: HDFC Bank, Home loan, 12 months from 5 Jan 2026, none paid before tracking. */
    private fun unscheduled(
        first: LocalDate = LocalDate.of(2026, 1, 5),
        before: Int = 0,
        tenure: Int? = 12,
    ): Loan =
        blocking {
            kit.loanSchedules.create(
                LoanDraft(
                    lender = "HDFC Bank",
                    name = "Home loan",
                    accountFragment = "1234",
                    emiAmount = Paise(2_500_000),
                    firstEmiDate = first,
                    tenureMonths = tenure,
                    emisBeforeTracking = before,
                    principal = Paise(300_000_000),
                    interestRateBps = 855,
                ),
                null,
                null,
                today,
            )
        }

    /** One EMI of [loan] paid by hand on [on], linked to it. */
    private fun linkedEmi(
        loan: Loan,
        on: LocalDate,
    ) = blocking {
        val saved = world.spend(on.atTime(12, 0).atZone(RoomTestKit.ZONE).toInstant(), world.item(2_500_000))
        kit.loanLinks.linkEmi(saved.transaction.meta.id, loan.meta.id)
    }

    @Test
    fun `a loan opened for its schedule shows the section on, with nothing chosen, and its facts read-only`() {
        val loan = unscheduled()

        val state = scheduleForm(loan).state.value

        state.scheduleMode shouldBe true
        state.editing shouldBe true
        state.tracking shouldBe true
        state.scheduleShown shouldBe true
        state.accountId shouldBe null
        state.mode shouldBe RuleMode.CONFIRM
        state.lender.text shouldBe "HDFC Bank"
        state.firstEmiOn shouldBe LocalDate.of(2026, 1, 5)
        state.linkedEmis shouldBe 0
    }

    @Test
    fun `the preview counts the linked EMIs as paid, as the schedule will`() {
        // 12 months from 5 Jan 2026, three EMIs paid by hand in Jan, Feb and Mar, and it is 10 Apr.
        now = Instant.parse("2026-04-10T06:30:00Z")
        val loan = unscheduled()
        for (month in 1..3) linkedEmi(loan, LocalDate.of(2026, month, 5))

        val vm = scheduleForm(loan)

        vm.state.value.linkedEmis shouldBe 3
        val preview = checkNotNull(vm.state.value.preview())
        preview.firstTracked shouldBe LocalDate.of(2026, 4, 5)
        preview.pastDue shouldBe 1
    }

    @Test
    fun `saving a schedule adds one rule after the linked EMIs, edits no loan and writes the due EMIs first`() {
        now = Instant.parse("2026-04-10T06:30:00Z")
        val loan = unscheduled()
        for (month in 1..3) linkedEmi(loan, LocalDate.of(2026, month, 5))
        val vm = scheduleForm(loan)
        val preview = checkNotNull(vm.state.value.preview())
        vm.onChange(LoanEditChange.PaysFrom(world.bank.meta.id))

        vm.saveAndWait()

        val rule = checkNotNull(ruleOf(loan))
        rule.kind shouldBe RuleKind.EMI
        rule.startDate shouldBe LocalDate.of(2026, 4, 5)
        rule.maxCount shouldBe 9
        rule.accountId shouldBe world.bank.meta.id
        rule.mode shouldBe RuleMode.CONFIRM
        loanTrail(loan) shouldBe listOf(AuditAction.CREATE)
        ruleTrail(rule) shouldBe listOf(AuditAction.CREATE)
        val occurrences = blocking { kit.occurrenceRepository.forRule(rule.meta.id) }
        occurrences.size shouldBe preview.pastDue
        occurrences.map { it.dueDate to it.state } shouldBe
            listOf(LocalDate.of(2026, 4, 5) to OccurrenceState.PENDING)
        logged() shouldBe emptyList()
    }

    @Test
    fun `Add automatically adds the due EMIs now, linked to the loan, on top of the ones already paid`() {
        now = Instant.parse("2026-04-10T06:30:00Z")
        val loan = unscheduled()
        for (month in 1..3) linkedEmi(loan, LocalDate.of(2026, month, 5))
        val vm = scheduleForm(loan)
        vm.onChange(LoanEditChange.PaysFrom(world.bank.meta.id))
        vm.onChange(LoanEditChange.Mode(RuleMode.AUTO))

        vm.saveAndWait()

        blocking { kit.loanOverview.detail(loan.meta.id) }!!.progress.paidCount shouldBe 4
    }

    @Test
    fun `the loan's own fields are not editable from here and are not written`() {
        val loan = unscheduled()
        val vm = scheduleForm(loan)
        vm.onChange(LoanEditChange.Lender("Someone else"))
        vm.onChange(LoanEditChange.EmiAmount("99,999"))
        vm.onChange(LoanEditChange.Tenure("6"))
        vm.onChange(LoanEditChange.PaysFrom(world.bank.meta.id))

        vm.saveAndWait()

        val saved = loans().single()
        saved.lender shouldBe "HDFC Bank"
        saved.emiAmount shouldBe Paise(2_500_000)
        saved.tenureMonths shouldBe 12
        checkNotNull(ruleOf(saved)).amount shouldBe Paise(2_500_000)
        loanTrail(saved) shouldBe listOf(AuditAction.CREATE)
    }

    @Test
    fun `saving without choosing the account shows it required and writes nothing`() {
        val loan = unscheduled()
        val vm = scheduleForm(loan)

        vm.submitAndSettle()

        vm.state.value.accountError shouldBe FieldError.Required
        vm.state.value.saved shouldBe false
        ruleOf(loan) shouldBe null
        logged() shouldBe emptyList()
    }

    @Test
    fun `a first EMI to track more than a year back is said by the form, nothing is written and nothing is logged`() {
        // First EMI 5 Jan 2025 with none paid or linked: the schedule would start about 700 days back, past 366.
        val loan = unscheduled(first = LocalDate.of(2025, 1, 5), tenure = 36)
        val vm = scheduleForm(loan)
        vm.onChange(LoanEditChange.PaysFrom(world.bank.meta.id))

        vm.state.value.scheduleTooOld shouldBe true
        vm.state.value.preview() shouldBe null
        vm.submitAndSettle()

        vm.state.value.scheduleTooOld shouldBe true
        vm.state.value.emisPaid.error shouldBe null
        vm.state.value.saveFailed shouldBe false
        vm.state.value.saved shouldBe false
        ruleOf(loan) shouldBe null
        loanTrail(loan) shouldBe listOf(AuditAction.CREATE)
        logged() shouldBe emptyList()
    }

    @Test
    fun `an account archived while the form was open is refused on Pays from`() {
        val loan = unscheduled()
        val vm = scheduleForm(loan)
        vm.onChange(LoanEditChange.PaysFrom(world.bank.meta.id))
        blocking { kit.accounts.archive(world.bank.meta.id) }

        vm.submitAndSettle()

        vm.state.value.accountError shouldBe FieldError.Unavailable
        ruleOf(loan) shouldBe null
        logged() shouldBe emptyList()
    }

    @Test
    fun `a schedule that appeared while the form was open is a failure with the fixed message, not a second rule`() {
        val loan = unscheduled()
        val vm = scheduleForm(loan)
        vm.onChange(LoanEditChange.PaysFrom(world.bank.meta.id))
        blocking {
            kit.loanSchedules.addSchedule(loan.meta.id, EmiSchedule(world.bank.meta.id, RuleMode.CONFIRM), today)
        }

        vm.submitAndSettle()

        vm.state.value.saveFailed shouldBe true
        blocking { kit.emiRules.ofLoan(loan.meta.id) }.size shouldBe 1
        logged() shouldBe listOf("entity_save_failed kind=LOAN")
    }

    @Test
    fun `a loan deleted while the form was open ends it as not found`() {
        val loan = unscheduled()
        val vm = scheduleForm(loan)
        vm.onChange(LoanEditChange.PaysFrom(world.bank.meta.id))
        blocking { kit.loanSchedules.delete(loan.meta.id) }

        vm.submitAndSettle()

        vm.state.value.notFound shouldBe true
        logged() shouldBe emptyList()
    }

    @Test
    fun `a failing write keeps the form, shows the fixed message and logs only the enum`() {
        val loan = unscheduled()
        val vm = scheduleForm(loan)
        vm.onChange(LoanEditChange.PaysFrom(world.bank.meta.id))
        audit.failure = IllegalStateException("secret Home loan 25000")
        ShadowLog.clear()

        vm.submit()
        awaitMain { vm.state.value.saveFailed }

        vm.state.value.saved shouldBe false
        ruleOf(loan) shouldBe null
        logged() shouldBe listOf("entity_save_failed kind=LOAN")
    }

    @Test
    fun `the schedule section is not opened for a loan that has a schedule, is closed or has every EMI paid`() {
        val scheduled = existing()
        scheduleForm(scheduled).state.value.scheduleMode shouldBe false
        scheduleForm(scheduled).state.value.tracking shouldBe true

        val closed = unscheduled()
        blocking { kit.loanSchedules.close(closed.meta.id, today) }
        scheduleForm(closed).state.value.scheduleMode shouldBe false
        scheduleForm(closed).state.value.scheduleShown shouldBe false

        val paid = unscheduled(first = LocalDate.of(2026, 10, 5), before = 1, tenure = 2)
        linkedEmi(paid, LocalDate.of(2026, 11, 5))
        scheduleForm(paid).state.value.scheduleMode shouldBe false
    }

    @Test
    fun `an unknown or deleted loan is not found in schedule mode too`() {
        val gone = unscheduled()
        blocking { kit.loanSchedules.delete(gone.meta.id) }

        open("no-such-loan", scheduleMode = true).state.value.notFound shouldBe true
        open(gone.meta.id.value, scheduleMode = true).state.value.notFound shouldBe true
    }

    @Test
    fun `a loan with no tenure can be given a schedule with no count`() {
        val loan = unscheduled(tenure = null)
        val vm = scheduleForm(loan)
        vm.onChange(LoanEditChange.PaysFrom(world.bank.meta.id))

        vm.saveAndWait()

        checkNotNull(ruleOf(loan)).maxCount shouldBe null
    }

    // --- an edit that would leave the schedule no EMI

    @Test
    fun `an edit refuses a tenure at or below the EMIs the schedule starts after and writes nothing`() {
        // 12 months from 5 Jan 2026, three EMIs paid by hand, then a schedule added: it starts after 3 and has 9.
        val loan = unscheduled()
        for (month in 1..3) linkedEmi(loan, LocalDate.of(2026, month, 5))
        blocking {
            kit.loanSchedules.addSchedule(loan.meta.id, EmiSchedule(world.bank.meta.id, RuleMode.CONFIRM), today)
        }
        val vm = editForm(loan)
        vm.state.value.scheduleStartsAfter shouldBe 3

        vm.onChange(LoanEditChange.Tenure("3"))
        vm.submitAndSettle()

        vm.state.value.tenure.error shouldBe FieldError.OutOfRange(4, 600)
        loanTrail(loan) shouldBe listOf(AuditAction.CREATE)
        checkNotNull(ruleOf(loan)).maxCount shouldBe 9
        logged() shouldBe emptyList()

        vm.onChange(LoanEditChange.Tenure("4"))
        vm.saveAndWait()

        loans().single().tenureMonths shouldBe 4
        checkNotNull(ruleOf(loan)).maxCount shouldBe 1
    }

    @Test
    fun `an edit of a loan whose schedule was there from the start is only held to the EMIs paid before tracking`() {
        val loan = existing()

        editForm(loan).state.value.scheduleStartsAfter shouldBe 36
    }

    @Test
    fun `a loan with no schedule starts after nothing`() {
        editForm(existing(schedule = null)).state.value.scheduleStartsAfter shouldBe 0
    }
}
