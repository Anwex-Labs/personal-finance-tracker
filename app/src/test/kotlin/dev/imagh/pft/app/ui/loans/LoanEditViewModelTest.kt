package dev.imagh.pft.app.ui.loans

import dev.imagh.pft.app.data.QueryWorld
import dev.imagh.pft.app.data.audit.RoomAuditLog
import dev.imagh.pft.app.log.SafeLog
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.app.testing.closeWhenIdle
import dev.imagh.pft.app.ui.common.FieldError
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.audit.AuditEntry
import dev.imagh.pft.ledger.audit.AuditLog
import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.loan.Loan
import dev.imagh.pft.ledger.loan.LoanDraft
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.OccurrenceState
import dev.imagh.pft.recurring.RecurringRule
import dev.imagh.pft.recurring.RuleKind
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.loan.EmiSchedule
import dev.imagh.pft.recurring.schedule.Frequency
import dev.imagh.pft.recurring.schedule.OccurrenceEngine
import dev.imagh.pft.recurring.schedule.RecurrenceSchedule
import io.kotest.matchers.shouldBe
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
import java.time.LocalDate

/**
 * [LoanEditViewModel] over real in-memory Room through the production wiring ([RoomTestKit], slice F6b, plan FD2,
 * FD10, FD11, FD13): what a valid form writes and audits (the loan, its EMI rule and the EMIs already due), which
 * field each refusal from core lands on, what an unexpected failure keeps and logs, and what an edit reads and may
 * change. The pure rules are `LoanEditRulesTest`'s. Today is 8 Dec 2026 (zone `Asia/Kolkata`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LoanEditViewModelTest {
    private val database = TestDatabase.create()
    private val audit = FailsOnDemand(RoomAuditLog(database.auditDao()))
    private val kit = RoomTestKit(database, auditLog = audit)
    private val world = QueryWorld(kit)
    private val today = LocalDate.of(2026, 12, 8)
    private val now = Instant.parse("2026-12-08T06:30:00Z")

    @Before
    fun start() {
        blocking {
            world.start()
            // First-run setup's categories: the schedule's rule is in the system "Loan EMI" one.
            kit.categories.seedDefaults()
        }
        ShadowLog.clear()
    }

    @After
    fun closeDatabase() = database.closeWhenIdle()

    private fun <T> blocking(block: suspend () -> T): T = runBlocking { block() }

    /** The real audit log until a test sets [failure]; then every append throws it and Room rolls the write back. */
    private class FailsOnDemand(
        private val real: AuditLog,
    ) : AuditLog {
        var failure: Throwable? = null
        var failedAppends = 0
            private set

        override suspend fun append(entry: AuditEntry) {
            failure?.let {
                failedAppends++
                throw it
            }
            real.append(entry)
        }
    }

    private fun newForm(): LoanEditViewModel = open(null)

    private fun editForm(
        loan: Loan,
        rawId: String = loan.meta.id.value,
    ): LoanEditViewModel = open(rawId)

    private fun open(rawId: String?): LoanEditViewModel =
        LoanEditViewModel(
            kit.loanSchedules,
            kit.loanOverview,
            kit.accounts,
            { Clock.fixed(now, RoomTestKit.ZONE) },
            rawId,
            kit.recurringCatchUp,
        ).also { awaitMain { it.state.value.loaded } }

    /** HDFC Bank, Home loan, Rs 25,000, first EMI 5 Jan 2023, 240 months, 36 already paid, paid from HDFC. */
    private fun LoanEditViewModel.fill(
        lender: String = "HDFC Bank",
        first: LocalDate = LocalDate.of(2023, 1, 5),
        paid: String = "36",
    ) {
        onChange(LoanEditChange.Lender(lender))
        onChange(LoanEditChange.Name("Home loan"))
        onChange(LoanEditChange.EmiAmount("25,000"))
        onChange(LoanEditChange.FirstEmi(first))
        onChange(LoanEditChange.Tenure("240"))
        onChange(LoanEditChange.EmisPaid(paid))
        onChange(LoanEditChange.PaysFrom(world.bank.meta.id))
    }

    private fun LoanEditViewModel.saveAndWait() {
        submit()
        awaitMain { state.value.saved }
    }

    /** Submits and waits until the save has ended one way or another (not saved, not saving). */
    private fun LoanEditViewModel.submitAndSettle() {
        submit()
        awaitMain { !state.value.saving }
    }

    private fun loans(): List<Loan> = blocking { kit.loanRepository.allLive() }

    private fun ruleOf(loan: Loan): RecurringRule? = blocking { kit.loanSchedules.scheduleOf(loan.meta.id) }

    private fun loanTrail(loan: Loan) = blocking { kit.trailOf("loan", loan.meta.id.value) }.map { it.action }

    private fun ruleTrail(rule: RecurringRule) =
        blocking { kit.trailOf("recurring_rule", rule.meta.id.value) }.map { it.action }

    private fun logged() = ShadowLog.getLogs().filter { it.tag == SafeLog.TAG }.map { it.msg }

    /** A loan made through core, with its schedule: HDFC Bank, Home loan, first EMI 5 Jan 2023, 36 of 240 paid. */
    private fun existing(schedule: EmiSchedule? = EmiSchedule(world.bank.meta.id, RuleMode.CONFIRM)): Loan =
        blocking {
            kit.loanSchedules.create(
                LoanDraft(
                    lender = "HDFC Bank",
                    name = "Home loan",
                    accountFragment = "1234",
                    emiAmount = Paise(2_500_000),
                    firstEmiDate = LocalDate.of(2023, 1, 5),
                    tenureMonths = 240,
                    emisBeforeTracking = 36,
                    principal = Paise(300_000_000),
                    interestRateBps = 855,
                ),
                schedule,
                null,
                today,
            )
        }

    // --- opening a new form

    @Test
    fun `a new form opens loaded on today with the active accounts, tracking and asking first`() {
        val state = newForm().state.value

        state.editing shouldBe false
        state.notFound shouldBe false
        state.today shouldBe today
        state.firstEmiOn shouldBe today
        state.tracking shouldBe true
        state.mode shouldBe RuleMode.CONFIRM
        state.emisPaid.text shouldBe "0"
        state.accounts.map { it.name } shouldBe listOf("HDFC", "HDFC Card", "SBI")
    }

    // --- saving

    @Test
    fun `a valid form saves the loan and its EMI rule from the first EMI not yet paid and audits one create each`() {
        val vm = newForm()
        vm.fill(lender = "  HDFC Bank  ")
        vm.onChange(LoanEditChange.Principal("30,00,000"))
        vm.onChange(LoanEditChange.Rate("8.55"))
        vm.onChange(LoanEditChange.Fragment("1234"))

        vm.saveAndWait()

        val loan = loans().single()
        loan.lender shouldBe "HDFC Bank"
        loan.name shouldBe "Home loan"
        loan.emiAmount shouldBe Paise(2_500_000)
        loan.firstEmiDate shouldBe LocalDate.of(2023, 1, 5)
        loan.tenureMonths shouldBe 240
        loan.emisBeforeTracking shouldBe 36
        loan.principal shouldBe Paise(300_000_000)
        loan.interestRateBps shouldBe 855
        loan.accountFragment shouldBe "1234"
        val rule = checkNotNull(ruleOf(loan))
        rule.kind shouldBe RuleKind.EMI
        rule.startDate shouldBe LocalDate.of(2026, 1, 5)
        rule.maxCount shouldBe 204
        rule.accountId shouldBe world.bank.meta.id
        rule.mode shouldBe RuleMode.CONFIRM
        loanTrail(loan) shouldBe listOf(AuditAction.CREATE)
        ruleTrail(rule) shouldBe listOf(AuditAction.CREATE)
        vm.state.value.saving shouldBe false
        logged() shouldBe emptyList()
    }

    @Test
    fun `Add automatically is saved as the rule's mode`() {
        val vm = newForm()
        vm.fill()
        vm.onChange(LoanEditChange.Mode(RuleMode.AUTO))

        vm.saveAndWait()

        checkNotNull(ruleOf(loans().single())).mode shouldBe RuleMode.AUTO
    }

    @Test
    fun `with tracking off the loan is saved with no EMI rule`() {
        val vm = newForm()
        vm.fill()
        vm.onChange(LoanEditChange.Track(false))

        vm.saveAndWait()

        val loan = loans().single()
        ruleOf(loan) shouldBe null
        blocking { kit.emiRules.ofLoan(loan.meta.id) } shouldBe emptyList()
        loanTrail(loan) shouldBe listOf(AuditAction.CREATE)
    }

    @Test
    fun `a rate of zero is saved as zero basis points and a third decimal is refused`() {
        val vm = newForm()
        vm.fill()
        vm.onChange(LoanEditChange.Rate("8.555"))
        vm.submitAndSettle()
        vm.state.value.rate.error shouldBe FieldError.InvalidRate
        loans() shouldBe emptyList()

        vm.onChange(LoanEditChange.Rate("0"))
        vm.saveAndWait()

        loans().single().interestRateBps shouldBe 0
    }

    @Test
    fun `an invalid form saves nothing, shows every error and does not log`() {
        val vm = newForm()
        vm.onChange(LoanEditChange.Tenure("601"))
        vm.onChange(LoanEditChange.Fragment("12a4"))

        vm.submit()

        val state = vm.state.value
        state.lender.error shouldBe FieldError.Required
        state.emiAmount.error shouldBe FieldError.Required
        state.tenure.error shouldBe FieldError.OutOfRange(1, 600)
        state.fragment.error shouldBe FieldError.InvalidLastFour
        state.accountError shouldBe FieldError.Required
        state.saving shouldBe false
        loans() shouldBe emptyList()
        logged() shouldBe emptyList()
    }

    @Test
    fun `EMIs already paid equal to the tenure are refused inline and nothing is saved`() {
        val vm = newForm()
        vm.fill(paid = "240")

        vm.submitAndSettle()

        vm.state.value.emisPaid.error shouldBe FieldError.OutOfRange(0, 239)
        loans() shouldBe emptyList()
        logged() shouldBe emptyList()
    }

    @Test
    fun `a double tap on Save writes one loan`() {
        val vm = newForm()
        vm.fill()

        vm.submit()
        vm.submit()
        awaitMain { vm.state.value.saved }
        vm.submit()

        loans().size shouldBe 1
    }

    // --- the EMIs already due

    @Test
    fun `saving a loan whose EMIs are due writes them as waiting dates before it reports saved, as the preview said`() {
        val vm = newForm()
        vm.fill()
        val preview = checkNotNull(vm.state.value.preview())

        vm.saveAndWait()

        val rule = checkNotNull(ruleOf(loans().single()))
        preview.firstTracked shouldBe LocalDate.of(2026, 1, 5)
        preview.pastDue shouldBe 12
        val occurrences = blocking { kit.occurrenceRepository.forRule(rule.meta.id) }
        occurrences.size shouldBe preview.pastDue
        occurrences.map { it.state }.toSet() shouldBe setOf(OccurrenceState.PENDING)
        occurrences.minOf { it.dueDate } shouldBe preview.firstTracked
    }

    @Test
    fun `the preview agrees with the dates the rule really has when a short month clamped the start`() {
        val vm = newForm()
        vm.fill(first = LocalDate.of(2025, 10, 31), paid = "4")
        val preview = checkNotNull(vm.state.value.preview())

        vm.saveAndWait()

        val rule = checkNotNull(ruleOf(loans().single()))
        rule.startDate shouldBe LocalDate.of(2026, 2, 28)
        rule.anchorDay shouldBe 31
        preview.firstTracked shouldBe rule.startDate
        val stored = RecurrenceSchedule(Frequency.MONTHLY, 1, rule.startDate, null, rule.maxCount, rule.anchorDay)
        preview.pastDue shouldBe OccurrenceEngine.dueDates(stored, rule.startDate, today).size
        blocking { kit.occurrenceRepository.forRule(rule.meta.id) }.size shouldBe preview.pastDue
    }

    @Test
    fun `a loan whose first EMI is still ahead writes no dates`() {
        val vm = newForm()
        vm.fill(first = today.plusDays(10), paid = "0")

        vm.saveAndWait()

        blocking { kit.occurrenceRepository.forRule(checkNotNull(ruleOf(loans().single())).meta.id) } shouldBe
            emptyList()
    }

    // --- refusals from core land on their field

    @Test
    fun `a first unpaid EMI over a year back is refused on EMIs already paid, writes no loan and logs nothing`() {
        val vm = newForm()
        vm.fill(paid = "24")

        vm.submitAndSettle()

        val state = vm.state.value
        state.emisPaid.error shouldBe FieldError.SetEmisPaid
        state.saved shouldBe false
        state.saveFailed shouldBe false
        loans() shouldBe emptyList()
        blocking { kit.recurringRuleRepository.allLive() } shouldBe emptyList()
        logged() shouldBe emptyList()

        vm.onChange(LoanEditChange.EmisPaid("36"))
        vm.state.value.emisPaid.error shouldBe null
        vm.saveAndWait()
        loans().size shouldBe 1
    }

    @Test
    fun `a first unpaid EMI exactly 366 days back is saved and 367 is refused`() {
        val vm = newForm()
        vm.fill(first = today.minusDays(367), paid = "0")
        vm.onChange(LoanEditChange.Tenure(""))

        vm.submitAndSettle()
        vm.state.value.emisPaid.error shouldBe FieldError.SetEmisPaid
        loans() shouldBe emptyList()

        vm.onChange(LoanEditChange.FirstEmi(today.minusDays(366)))
        vm.saveAndWait()
        loans().size shouldBe 1
    }

    @Test
    fun `a start that is too old with tracking off is no problem because there is no schedule`() {
        val vm = newForm()
        vm.fill(paid = "0")
        vm.onChange(LoanEditChange.Track(false))

        vm.saveAndWait()

        loans().size shouldBe 1
    }

    @Test
    fun `an account archived while the form was open is refused on Pays from and no loan is left behind`() {
        val vm = newForm()
        vm.fill()
        blocking { kit.accounts.archive(world.bank.meta.id) }

        vm.submitAndSettle()

        vm.state.value.accountError shouldBe FieldError.Unavailable
        vm.state.value.saveFailed shouldBe false
        vm.state.value.notFound shouldBe false
        loans() shouldBe emptyList()
        logged() shouldBe emptyList()
    }

    @Test
    fun `an account deleted or gone is refused on Pays from like an archived one`() {
        val vm = newForm()
        vm.fill()
        blocking { kit.accounts.delete(world.savings.meta.id) }
        vm.onChange(LoanEditChange.PaysFrom(world.savings.meta.id))
        vm.submitAndSettle()
        vm.state.value.accountError shouldBe FieldError.Unavailable

        vm.onChange(LoanEditChange.PaysFrom(AccountId("no-such-account")))
        vm.submitAndSettle()
        vm.state.value.accountError shouldBe FieldError.Unavailable
        vm.state.value.notFound shouldBe false
        loans() shouldBe emptyList()
        logged() shouldBe emptyList()
    }

    // --- unexpected failure

    @Test
    fun `a failing audit keeps the text, resets saving, sets saveFailed and logs only the enum`() {
        val vm = newForm()
        vm.fill(lender = "Secret Lender")
        vm.onChange(LoanEditChange.Principal(" 12,345 "))
        audit.failure = IllegalStateException("secret detail Secret Lender 12345 HDFC 1234")
        ShadowLog.clear()

        vm.submit()
        awaitMain { vm.state.value.saveFailed }

        val state = vm.state.value
        (audit.failedAppends > 0) shouldBe true
        state.saving shouldBe false
        state.saved shouldBe false
        state.lender.text shouldBe "Secret Lender"
        state.principal.text shouldBe " 12,345 "
        loans() shouldBe emptyList()
        logged() shouldBe listOf("entity_save_failed kind=LOAN")
    }

    @Test
    fun `after a failure a retry saves once and editing a field clears the message`() {
        val vm = newForm()
        vm.fill()
        audit.failure = IllegalStateException("disk")
        vm.submit()
        awaitMain { vm.state.value.saveFailed }
        vm.onChange(LoanEditChange.Name("Home"))
        vm.state.value.saveFailed shouldBe false

        audit.failure = null
        vm.saveAndWait()

        loans().size shouldBe 1
        vm.state.value.saveFailed shouldBe false
    }

    // --- editing

    @Test
    fun `an edit prefills the loan and its schedule`() {
        val loan = existing()

        val state = editForm(loan).state.value

        state.editing shouldBe true
        state.lender.text shouldBe "HDFC Bank"
        state.name.text shouldBe "Home loan"
        state.emiAmount.text shouldBe "25,000.00"
        state.firstEmiOn shouldBe LocalDate.of(2023, 1, 5)
        state.tenure.text shouldBe "240"
        state.emisPaid.text shouldBe "36"
        state.principal.text shouldBe "30,00,000.00"
        state.rate.text shouldBe "8.55"
        state.fragment.text shouldBe "1234"
        state.tracking shouldBe true
        state.scheduleShown shouldBe true
        state.accountId shouldBe world.bank.meta.id
        state.mode shouldBe RuleMode.CONFIRM
        state.preview() shouldBe null
    }

    @Test
    fun `an edit of a loan with no schedule shows no schedule section`() {
        val loan = existing(schedule = null)

        val state = editForm(loan).state.value

        state.tracking shouldBe false
        state.scheduleShown shouldBe false
        state.accountId shouldBe null
    }

    @Test
    fun `changing the EMI amount writes one loan update and one rule update and leaves the fixed facts alone`() {
        val loan = existing()
        val vm = editForm(loan)
        vm.onChange(LoanEditChange.EmiAmount("26,000"))
        vm.onChange(LoanEditChange.FirstEmi(LocalDate.of(2020, 1, 1)))
        vm.onChange(LoanEditChange.EmisPaid("5"))
        vm.onChange(LoanEditChange.Track(false))

        vm.saveAndWait()

        val saved = loans().single()
        saved.emiAmount shouldBe Paise(2_600_000)
        saved.firstEmiDate shouldBe LocalDate.of(2023, 1, 5)
        saved.emisBeforeTracking shouldBe 36
        val rule = checkNotNull(ruleOf(saved))
        rule.amount shouldBe Paise(2_600_000)
        rule.startDate shouldBe LocalDate.of(2026, 1, 5)
        loanTrail(saved) shouldBe listOf(AuditAction.CREATE, AuditAction.UPDATE)
        ruleTrail(rule) shouldBe listOf(AuditAction.CREATE, AuditAction.UPDATE)
        blocking { kit.recurringRuleRepository.allLive() }.size shouldBe 1
    }

    @Test
    fun `an edit never runs the catch-up`() {
        // Created through core, so its past EMIs have not been written; saving an edit must not write them.
        val loan = existing()
        val vm = editForm(loan)
        vm.onChange(LoanEditChange.EmiAmount("26,000"))

        vm.saveAndWait()

        blocking { kit.occurrenceRepository.forRule(checkNotNull(ruleOf(loan)).meta.id) } shouldBe emptyList()
    }

    @Test
    fun `an edit that changes the tenure moves the rule's count and one that changes nothing writes nothing`() {
        val loan = existing()
        val vm = editForm(loan)
        vm.onChange(LoanEditChange.Tenure("228"))
        vm.saveAndWait()
        checkNotNull(ruleOf(loan)).maxCount shouldBe 192

        val again = editForm(loan)
        again.saveAndWait()

        loanTrail(loan) shouldBe listOf(AuditAction.CREATE, AuditAction.UPDATE)
        ruleTrail(checkNotNull(ruleOf(loan))) shouldBe listOf(AuditAction.CREATE, AuditAction.UPDATE)
    }

    @Test
    fun `an edit can change where the EMIs are paid from and what happens when one falls due`() {
        val loan = existing()
        val vm = editForm(loan)
        vm.onChange(LoanEditChange.PaysFrom(world.savings.meta.id))
        vm.onChange(LoanEditChange.Mode(RuleMode.AUTO))

        vm.saveAndWait()

        val rule = checkNotNull(ruleOf(loan))
        rule.accountId shouldBe world.savings.meta.id
        rule.mode shouldBe RuleMode.AUTO
        loanTrail(loan) shouldBe listOf(AuditAction.CREATE)
    }

    @Test
    fun `an edit of a loan with no schedule saves the loan and creates no rule`() {
        val loan = existing(schedule = null)
        val vm = editForm(loan)
        vm.onChange(LoanEditChange.Lender("SBI"))

        vm.saveAndWait()

        loans().single().lender shouldBe "SBI"
        ruleOf(loan) shouldBe null
    }

    @Test
    fun `an edit refuses a tenure that is not above the EMIs already paid and writes nothing`() {
        val loan = existing()
        val vm = editForm(loan)
        vm.onChange(LoanEditChange.Tenure("36"))

        vm.submitAndSettle()

        vm.state.value.tenure.error shouldBe FieldError.OutOfRange(37, 600)
        loanTrail(loan) shouldBe listOf(AuditAction.CREATE)
        logged() shouldBe emptyList()
    }

    @Test
    fun `a closed loan can be edited`() {
        val loan = existing()
        blocking { kit.loanSchedules.close(loan.meta.id, today) }
        val vm = editForm(loan)
        vm.onChange(LoanEditChange.Name("Old home loan"))

        vm.saveAndWait()

        loans().single().name shouldBe "Old home loan"
    }

    @Test
    fun `an unknown, blank, deleted or malformed id is not found and nothing is read as an id`() {
        val loan = existing()
        val gone = existing()
        blocking { kit.loanSchedules.delete(gone.meta.id) }

        for (raw in listOf("", "  ", "no-such-loan", "l' OR '1'='1", gone.meta.id.value)) {
            editForm(loan, raw).state.value.notFound shouldBe true
        }
    }

    @Test
    fun `a loan deleted while its edit was open ends the form as not found and logs nothing`() {
        val loan = existing()
        val vm = editForm(loan)
        vm.onChange(LoanEditChange.Name("Renamed"))
        blocking { kit.loanSchedules.delete(loan.meta.id) }

        vm.submitAndSettle()

        vm.state.value.notFound shouldBe true
        vm.state.value.saveFailed shouldBe false
        logged() shouldBe emptyList()
    }
}
