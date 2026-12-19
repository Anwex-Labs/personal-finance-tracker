package dev.imagh.pft.app.ui.loans

import dev.imagh.pft.app.data.QueryWorld
import dev.imagh.pft.app.data.audit.RoomAuditLog
import dev.imagh.pft.app.log.SafeLog
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.app.testing.closeWhenIdle
import dev.imagh.pft.app.ui.transactions.NameLookups
import dev.imagh.pft.ledger.audit.AuditEntry
import dev.imagh.pft.ledger.audit.AuditLog
import dev.imagh.pft.ledger.audit.AuditQueries
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.loan.Loan
import dev.imagh.pft.ledger.loan.LoanDraft
import dev.imagh.pft.ledger.tx.TransactionRunner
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
 * The shared world of the loan detail's ViewModel tests (slice F6c): real in-memory Room through the production
 * wiring ([RoomTestKit]), an audit log that can be made to fail, a runner that counts the reads' transactions, and a
 * clock a test can move. Today is 8 Dec 2026 (zone `Asia/Kolkata`). Not a test itself.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
internal abstract class LoanDetailViewModelTestBase {
    protected val database = TestDatabase.create()
    protected val audit = FailsOnDemand(RoomAuditLog(database.auditDao()))
    protected val kit = RoomTestKit(database, auditLog = audit)
    protected val world = QueryWorld(kit)
    protected val zone = RoomTestKit.ZONE
    protected val today: LocalDate = LocalDate.of(2026, 12, 8)

    /** 12:00 IST on [today]; a test moves it to cross days and months. */
    protected var now: Instant = Instant.parse("2026-12-08T06:30:00Z")
    protected val clock = { Clock.fixed(now, zone) }

    /** The reads' own transactions: one per read of the detail. */
    protected val readRuns = CountingRunner(kit.runner)

    /** The audit queries as the History reads them, counting how many loans' history were asked for. */
    protected val historyReads = CountingAuditQueries(kit.auditQueries)

    protected val reads =
        LoanDetailReads(
            readRuns,
            kit.loanOverview,
            kit.loanSchedules,
            kit.recurringOverview,
            kit.transactions,
            LoanDetailLookups(
                LoanHistorySource(historyReads, kit.identity, kit.recordNames),
            ) { NameLookups.read(kit.accounts, kit.categories, kit.tags) },
        )

    @Before
    fun start() {
        blocking {
            world.start()
            // First-run setup's categories: a schedule's rule is in the system "Loan EMI" one.
            kit.categories.seedDefaults()
        }
        ShadowLog.clear()
    }

    @After
    fun closeDatabase() = database.closeWhenIdle()

    protected fun <T> blocking(block: suspend () -> T): T = runBlocking { block() }

    /** Counts the transactions it runs. */
    protected class CountingRunner(
        private val real: TransactionRunner,
    ) : TransactionRunner {
        var runs = 0
            private set

        override suspend fun <T> inTransaction(block: suspend () -> T): T {
            runs++
            return real.inTransaction(block)
        }
    }

    /** The real audit queries, counting the loan histories asked for. */
    protected class CountingAuditQueries(
        private val real: AuditQueries,
    ) : AuditQueries by real {
        var loanReads = 0
            private set

        override suspend fun forLoan(id: LoanId): List<AuditEntry> {
            loanReads++
            return real.forLoan(id)
        }
    }

    /** The real audit log until a test sets [failure]; then every append throws it and Room rolls the write back. */
    protected class FailsOnDemand(
        private val real: AuditLog,
    ) : AuditLog {
        var failure: Throwable? = null

        override suspend fun append(entry: AuditEntry) {
            failure?.let { throw it }
            real.append(entry)
        }
    }

    /**
     * HDFC Bank, Home loan, ending 1234, Rs 25,000 on the 5th, 12 months from [first] with [before] paid before
     * tracking, through the real service. [schedule] pays from HDFC and asks first unless said, or is null for a
     * loan with no schedule.
     */
    protected fun loan(
        first: LocalDate = LocalDate.of(2026, 10, 5),
        before: Int = 0,
        schedule: EmiSchedule? = EmiSchedule(world.bank.meta.id, RuleMode.CONFIRM),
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
                schedule,
                null,
                today,
            )
        }

    /** Runs the catch-up for the clock's day, as the foreground trigger would. */
    protected fun catchUpNow() = blocking { kit.recurringCatchUp.catchUp(LocalDate.now(clock()), zone) }

    /** Moves the clock to noon IST on [date]. */
    protected fun moveTo(date: LocalDate) {
        now = date.atTime(12, 0).atZone(zone).toInstant()
    }

    /** Opens loan [id] (raw, untrusted text) and waits until the first read has finished. */
    protected fun detail(id: String?): LoanDetailViewModel =
        LoanDetailViewModel(id, reads, kit.loanSchedules, kit.recurringCatchUp, clock).also {
            awaitMain { it.state.value.loaded }
        }

    protected fun detail(loan: Loan) = detail(loan.meta.id.value)

    protected fun ruleOf(loan: Loan): RecurringRule? = blocking { kit.loanSchedules.scheduleOf(loan.meta.id) }

    protected fun loanTrail(loan: Loan) = blocking { kit.trailOf("loan", loan.meta.id.value) }.map { it.action }

    protected fun logged() = ShadowLog.getLogs().filter { it.tag == SafeLog.TAG }.map { it.msg }
}
