package dev.imagh.pft.app.ui.loans

import dev.imagh.pft.app.data.QueryWorld
import dev.imagh.pft.app.data.audit.RoomAuditLog
import dev.imagh.pft.app.log.SafeLog
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.app.testing.closeWhenIdle
import dev.imagh.pft.ledger.audit.AuditEntry
import dev.imagh.pft.ledger.audit.AuditLog
import dev.imagh.pft.ledger.loan.Loan
import dev.imagh.pft.ledger.loan.LoanDraft
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.RecurringRule
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.loan.EmiSchedule
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.time.Clock
import java.time.Instant
import java.time.LocalDate

/**
 * The shared world of the loan form's ViewModel tests (slice F6b, F6c): real in-memory Room through the production
 * wiring ([RoomTestKit]), an audit log that can be made to fail, a clock a test can move, and helpers to open the
 * form, fill and submit it and read what it wrote. Today is 8 Dec 2026 (zone `Asia/Kolkata`). Not a test itself.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
internal abstract class LoanEditViewModelTestBase {
    protected val database = TestDatabase.create()
    protected val audit = FailsOnDemand(RoomAuditLog(database.auditDao()))
    protected val kit = RoomTestKit(database, auditLog = audit)
    protected val world = QueryWorld(kit)
    protected val today = LocalDate.of(2026, 12, 8)
    protected var now = Instant.parse("2026-12-08T06:30:00Z")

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

    protected fun <T> blocking(block: suspend () -> T): T = runBlocking { block() }

    /** The real audit log until a test sets [failure]; then every append throws it and Room rolls the write back. */
    protected class FailsOnDemand(
        protected val real: AuditLog,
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

    protected fun newForm(): LoanEditViewModel = open(null)

    protected fun editForm(
        loan: Loan,
        rawId: String = loan.meta.id.value,
    ): LoanEditViewModel = open(rawId)

    protected fun open(
        rawId: String?,
        scheduleMode: Boolean = false,
        convert: String? = null,
    ): LoanEditViewModel =
        LoanEditViewModel(
            kit.loanSchedules,
            kit.loanOverview,
            kit.accounts,
            { Clock.fixed(now, RoomTestKit.ZONE) },
            rawId,
            kit.recurringCatchUp,
            scheduleMode,
            convert?.let { ConvertRequest(it, kit.transactions) },
        ).also { awaitMain { it.state.value.loaded } }

    /** The form for converting purchase [raw] (the route's `convert=`, untrusted text) into a new loan. */
    protected fun convertForm(raw: String): LoanEditViewModel = open(null, convert = raw)

    /** The form for giving [loan], which has no schedule, one (the loan detail's "Set up EMI schedule"). */
    protected fun scheduleForm(loan: Loan): LoanEditViewModel = open(loan.meta.id.value, scheduleMode = true)

    /** HDFC Bank, Home loan, Rs 25,000, first EMI 5 Jan 2023, 240 months, 36 already paid, paid from HDFC. */
    protected fun LoanEditViewModel.fill(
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

    protected fun LoanEditViewModel.saveAndWait() {
        submit()
        awaitMain { state.value.saved }
    }

    /** Submits and waits until the save has ended one way or another (not saved, not saving). */
    protected fun LoanEditViewModel.submitAndSettle() {
        submit()
        awaitMain { !state.value.saving }
    }

    protected fun loans(): List<Loan> = blocking { kit.loanRepository.allLive() }

    protected fun ruleOf(loan: Loan): RecurringRule? = blocking { kit.loanSchedules.scheduleOf(loan.meta.id) }

    protected fun loanTrail(loan: Loan) = blocking { kit.trailOf("loan", loan.meta.id.value) }.map { it.action }

    protected fun ruleTrail(rule: RecurringRule) =
        blocking { kit.trailOf("recurring_rule", rule.meta.id.value) }.map { it.action }

    protected fun logged() = ShadowLog.getLogs().filter { it.tag == SafeLog.TAG }.map { it.msg }

    /** A loan made through core, with its schedule: HDFC Bank, Home loan, first EMI 5 Jan 2023, 36 of 240 paid. */
    protected fun existing(schedule: EmiSchedule? = EmiSchedule(world.bank.meta.id, RuleMode.CONFIRM)): Loan =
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
}
