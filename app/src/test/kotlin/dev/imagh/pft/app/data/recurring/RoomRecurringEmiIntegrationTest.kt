package dev.imagh.pft.app.data.recurring

import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.runSuspending
import dev.imagh.pft.budget.BudgetCounting
import dev.imagh.pft.budget.BudgetDraft
import dev.imagh.pft.budget.BudgetScope
import dev.imagh.pft.budget.period.BudgetSchedule
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.account.Account
import dev.imagh.pft.ledger.account.AccountDraft
import dev.imagh.pft.ledger.account.AccountType
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.audit.AuditSource
import dev.imagh.pft.ledger.category.SystemCategory
import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.ledger.loan.Loan
import dev.imagh.pft.ledger.loan.LoanDraft
import dev.imagh.pft.ledger.query.TimeWindow
import dev.imagh.pft.ledger.transaction.TxnSource
import dev.imagh.pft.ledger.transaction.TxnState
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.CatchUpResult
import dev.imagh.pft.recurring.ConfirmAdjust
import dev.imagh.pft.recurring.Occurrence
import dev.imagh.pft.recurring.OccurrenceRepository
import dev.imagh.pft.recurring.OccurrenceState
import dev.imagh.pft.recurring.RecurringCatchUp
import dev.imagh.pft.recurring.RecurringRule
import dev.imagh.pft.recurring.RecurringStores
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.loan.EmiSchedule
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicInteger

/**
 * Catch-up and confirm link a loan's EMIs through the real stack (slice F5b, plan FD12): `RecurringCatchUp`,
 * `LoanLinks` and the audited writer over the Room repositories and in-memory SQLite, zone `Asia/Kolkata`, today
 * fixed at 8 Dec 2026. The loan's first EMI is 8 Oct 2026, so one run owes three EMIs (8 Oct, 8 Nov, 8 Dec).
 * Every claim is on **rows**: transactions with a `loan_id`, occurrences and audit entries.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RoomRecurringEmiIntegrationTest {
    private val database = TestDatabase.create()
    private val kit = RoomTestKit(database)
    private val today = LocalDate.of(2026, 12, 8)
    private val zone = RoomTestKit.ZONE
    private lateinit var bank: Account
    private lateinit var loan: Loan
    private lateinit var rule: RecurringRule

    @Before
    fun setUp() =
        runSuspending {
            kit.initialise()
            kit.categories.seedDefaults()
            bank = kit.accounts.create(AccountDraft("HDFC", AccountType.BANK, Paise(0)))
        }

    @After
    fun closeDatabase() = database.close()

    private suspend fun emiLoan(mode: RuleMode) {
        loan =
            kit.loanSchedules.create(
                LoanDraft(
                    lender = "HDFC Bank",
                    emiAmount = Paise(EMI),
                    firstEmiDate = LocalDate.of(2026, 10, 8),
                    tenureMonths = 12,
                ),
                EmiSchedule(bank.meta.id, mode),
                null,
                today,
            )
        rule = checkNotNull(kit.loanSchedules.scheduleOf(loan.meta.id))
    }

    private suspend fun catchUp() = kit.recurringCatchUp.catchUp(today, zone)

    /** One number from [sql], whose `?` are bound to [args] (no value is ever written into the text). */
    private fun scalar(
        sql: String,
        vararg args: Any,
    ): Int =
        database.openHelper.writableDatabase.query(sql, arrayOf(*args)).use {
            it.moveToFirst()
            it.getInt(0)
        }

    private fun count(table: String) = scalar("SELECT COUNT(*) FROM $table")

    private fun auditCount(type: String) = scalar("SELECT COUNT(*) FROM audit_entry WHERE entity_type = ?", type)

    private fun linkedCount() = scalar("SELECT COUNT(*) FROM ledger_transaction WHERE loan_id = ?", loan.meta.id.value)

    /** The occurrence store as a run sees it when another run wrote since: [forRule] shows what [shown] says. */
    private class StaleOccurrences(
        private val real: OccurrenceRepository,
        private val shown: suspend () -> List<Occurrence>,
    ) : OccurrenceRepository by real {
        override suspend fun forRule(ruleId: RecurringRuleId) = shown()
    }

    @Test
    fun `an EMI made by catch-up is in the loan detail and in an AUTO budget on Loan EMI`() =
        runSuspending {
            emiLoan(RuleMode.AUTO)
            val loanEmi = checkNotNull(kit.categoryRepository.bySystemKey(SystemCategory.LOAN_EMI))
            val budget =
                kit.budgets.create(
                    BudgetDraft(
                        "Loans",
                        BudgetSchedule(PeriodType.MONTHLY, LocalDate.of(2026, 12, 1)),
                        Paise(BUDGET_LIMIT),
                        BudgetCounting.Auto(BudgetScope(setOf(loanEmi.meta.id))),
                    ),
                )

            catchUp() shouldBe CatchUpResult(created = 3, pending = 0, blocked = 0, failedRules = 0)

            val detail = checkNotNull(kit.loanOverview.detail(loan.meta.id))
            detail.emiCount shouldBe 3
            detail.progress.paidCount shouldBe 3
            // Newest first: 8 Dec, 8 Nov, 8 Oct.
            detail.emis.map { it.occurredAt } shouldContainExactly
                listOf(12, 11, 10).map { month ->
                    val date = LocalDate.of(2026, month, 8)
                    Instant.ofEpochMilli(TimeWindow.ofDates(date, date, zone).startMs)
                }
            detail.emis.forEach {
                it.state shouldBe TxnState.UNVERIFIED
                it.source shouldBe TxnSource.RECURRING
                it.amount shouldBe Paise(EMI)
            }
            val summary = kit.budgetProgress.overview(today, zone).single { it.budget.meta.id == budget.meta.id }
            summary.progress.spent shouldBe Paise(EMI)
            summary.progress.remaining shouldBe Paise(BUDGET_LIMIT - EMI)
        }

    @Test
    fun `each EMI is audited as a create and a loan link, and its line as a create, all by the engine`() =
        runSuspending {
            emiLoan(RuleMode.AUTO)

            catchUp()

            count("ledger_transaction") shouldBe 3
            linkedCount() shouldBe 3
            // 3 CREATEs and 3 `loan_id` UPDATEs of the transaction, 3 CREATEs of its line.
            auditCount("ledger_transaction") shouldBe 6
            auditCount("transaction_line") shouldBe 3
            kit.transactionRepository.linkedToLoan(loan.meta.id).forEach { emi ->
                val trail = kit.trailOf("ledger_transaction", emi.meta.id.value)
                trail.map { it.action to it.source } shouldContainExactly
                    listOf(
                        AuditAction.CREATE to AuditSource.RECURRING,
                        AuditAction.UPDATE to AuditSource.RECURRING,
                    )
                trail
                    .last()
                    .changes.keys
                    .contains("loan_id") shouldBe true
                val line = checkNotNull(kit.transactions.get(emi.meta.id)).lines.single()
                kit.trailOf("transaction_line", line.meta.id.value).map { it.action to it.source } shouldContainExactly
                    listOf(AuditAction.CREATE to AuditSource.RECURRING)
            }
        }

    @Test
    fun `a second run writes no row`() =
        runSuspending {
            emiLoan(RuleMode.AUTO)
            catchUp()
            val before = listOf(count("ledger_transaction"), count("audit_entry"), count("recurring_occurrence"))

            catchUp() shouldBe CatchUpResult(0, 0, 0, 0)

            listOf(count("ledger_transaction"), count("audit_entry"), count("recurring_occurrence")) shouldBe before
        }

    @Test
    fun `two catch-ups launched together leave exactly one linked EMI per date`() =
        runSuspending {
            emiLoan(RuleMode.AUTO)

            val results =
                withContext(Dispatchers.Default) {
                    listOf(async { catchUp() }, async { catchUp() }).awaitAll()
                }

            results.sumOf { it.created } shouldBe 3
            results.sumOf { it.failedRules } shouldBe 0
            count("ledger_transaction") shouldBe 3
            linkedCount() shouldBe 3
            count("recurring_occurrence") shouldBe 3
            auditCount("ledger_transaction") shouldBe 6
            checkNotNull(kit.loanOverview.detail(loan.meta.id)).progress.paidCount shouldBe 3
        }

    @Test
    fun `two catch-ups that both read no rows before either writes still leave one linked EMI per date`() =
        runSuspending {
            emiLoan(RuleMode.AUTO)
            // Both runs read the (empty) occurrence list first, so each believes all three dates are missing: the
            // worst case of two runs racing. Each date's own transaction then finds the other run's row and leaves it.
            val arrived = AtomicInteger()
            val bothRead = CompletableDeferred<Unit>()
            val staleEmpty: suspend () -> List<Occurrence> = {
                val before = kit.occurrenceRepository.forRule(rule.meta.id)
                if (arrived.incrementAndGet() == 2) bothRead.complete(Unit)
                withTimeout(GATE_TIMEOUT_MS) { bothRead.await() }
                before
            }
            val stores =
                RecurringStores(kit.recurringRuleRepository, StaleOccurrences(kit.occurrenceRepository, staleEmpty))
            val racing =
                RecurringCatchUp(kit.runner, kit.writer, stores, kit.transactions, kit.transfers, kit.loanLinks)

            val results =
                withContext(Dispatchers.Default) {
                    listOf(async { racing.catchUp(today, zone) }, async { racing.catchUp(today, zone) }).awaitAll()
                }

            results.sumOf { it.created } shouldBe 3
            results.sumOf { it.failedRules } shouldBe 0
            count("ledger_transaction") shouldBe 3
            linkedCount() shouldBe 3
            count("recurring_occurrence") shouldBe 3
            auditCount("ledger_transaction") shouldBe 6
            auditCount("transaction_line") shouldBe 3
        }

    @Test
    fun `a loan deleted directly rolls every date back whole and leaves them waiting`() =
        runSuspending {
            emiLoan(RuleMode.AUTO)
            kit.loans.delete(loan.meta.id)
            val auditBefore = count("audit_entry")

            catchUp() shouldBe CatchUpResult(created = 0, pending = 0, blocked = 3, failedRules = 0)

            count("ledger_transaction") shouldBe 0
            count("transaction_line") shouldBe 0
            auditCount("ledger_transaction") shouldBe 0
            auditCount("transaction_line") shouldBe 0
            // Only the three waiting occurrences and their audit entries were written.
            count("audit_entry") shouldBe auditBefore + 3
            kit.occurrenceRepository.forRule(rule.meta.id).map { it.state to it.transactionId } shouldBe
                List(3) { OccurrenceState.PENDING to null }
        }

    @Test
    fun `a confirm writes a verified EMI of the loan, audited as the user`() =
        runSuspending {
            emiLoan(RuleMode.CONFIRM)
            catchUp() shouldBe CatchUpResult(created = 0, pending = 3, blocked = 0, failedRules = 0)

            val done =
                kit.recurringCatchUp.confirm(rule.meta.id, LocalDate.of(2026, 11, 8), ConfirmAdjust(), today, zone)

            done.state shouldBe OccurrenceState.CREATED
            linkedCount() shouldBe 1
            val emi = checkNotNull(kit.transactionRepository.get(checkNotNull(done.transactionId)))
            emi.loanId shouldBe loan.meta.id
            emi.state shouldBe TxnState.VERIFIED
            kit.trailOf("ledger_transaction", emi.meta.id.value).map { it.action to it.source } shouldContainExactly
                listOf(AuditAction.CREATE to AuditSource.MANUAL, AuditAction.UPDATE to AuditSource.MANUAL)
        }

    @Test
    fun `a confirm for a loan deleted directly is refused and writes nothing`() =
        runSuspending {
            emiLoan(RuleMode.CONFIRM)
            catchUp()
            kit.loans.delete(loan.meta.id)
            val before = listOf(count("ledger_transaction"), count("audit_entry"), count("recurring_occurrence"))

            val error =
                shouldThrow<LedgerError.Deleted> {
                    kit.recurringCatchUp.confirm(rule.meta.id, LocalDate.of(2026, 11, 8), ConfirmAdjust(), today, zone)
                }

            error.what shouldBe "loan"
            listOf(count("ledger_transaction"), count("audit_entry"), count("recurring_occurrence")) shouldBe before
            kit.occurrenceRepository
                .forRule(rule.meta.id)
                .map { it.state }
                .toSet() shouldBe
                setOf(OccurrenceState.PENDING)
        }

    @Test
    fun `a loan whose first EMI is the 31st gets EMIs on the real days after a short month, over Room`() =
        runSuspending {
            val onMay1 = LocalDate.of(2026, 5, 1)
            loan =
                kit.loanSchedules.create(
                    LoanDraft(
                        lender = "HDFC Bank",
                        emiAmount = Paise(EMI),
                        firstEmiDate = LocalDate.of(2025, 10, 31),
                        tenureMonths = 12,
                        emisBeforeTracking = 4,
                    ),
                    EmiSchedule(bank.meta.id, RuleMode.AUTO),
                    null,
                    onMay1,
                )
            rule = checkNotNull(kit.loanSchedules.scheduleOf(loan.meta.id))

            // 4 paid: the start is 28 Feb 2026 (31 Oct plus 4 months, clamped) and the rule remembers the 31st.
            rule.startDate shouldBe LocalDate.of(2026, 2, 28)
            rule.anchorDay shouldBe 31
            kit.recurringCatchUp.catchUp(onMay1, zone) shouldBe
                CatchUpResult(created = 3, pending = 0, blocked = 0, failedRules = 0)

            val detail = checkNotNull(kit.loanOverview.detail(loan.meta.id))
            detail.emiCount shouldBe 3
            detail.progress.paidCount shouldBe 7
            // Newest first: 30 Apr, 31 Mar, 28 Feb (the clamped start itself, not the 28th of every month).
            detail.emis.map { it.occurredAt } shouldContainExactly
                listOf(LocalDate.of(2026, 4, 30), LocalDate.of(2026, 3, 31), LocalDate.of(2026, 2, 28)).map { date ->
                    Instant.ofEpochMilli(TimeWindow.ofDates(date, date, zone).startMs)
                }
            // A second run owes nothing more and a rule read back from Room has the same anchor.
            kit.recurringCatchUp.catchUp(onMay1, zone) shouldBe CatchUpResult(0, 0, 0, 0)
            checkNotNull(kit.loanSchedules.scheduleOf(loan.meta.id)).anchorDay shouldBe 31
        }

    private companion object {
        const val EMI = 45_000_00L
        const val BUDGET_LIMIT = 100_000_00L
        const val GATE_TIMEOUT_MS = 30_000L
    }
}
