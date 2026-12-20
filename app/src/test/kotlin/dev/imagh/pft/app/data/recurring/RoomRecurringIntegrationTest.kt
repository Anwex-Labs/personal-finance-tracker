package dev.imagh.pft.app.data.recurring

import android.database.sqlite.SQLiteConstraintException
import dev.imagh.pft.app.data.QueryWorld
import dev.imagh.pft.app.data.audit.RoomAuditLog
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.runSuspending
import dev.imagh.pft.budget.BudgetCounting
import dev.imagh.pft.budget.BudgetDraft
import dev.imagh.pft.budget.BudgetScope
import dev.imagh.pft.budget.period.BudgetSchedule
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.audit.AuditEntry
import dev.imagh.pft.ledger.audit.AuditLog
import dev.imagh.pft.ledger.audit.AuditSource
import dev.imagh.pft.ledger.ids.OccurrenceId
import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.ledger.query.LedgerEntry
import dev.imagh.pft.ledger.query.TimeWindow
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.TxnSource
import dev.imagh.pft.ledger.transaction.TxnState
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.CatchUpResult
import dev.imagh.pft.recurring.Occurrence
import dev.imagh.pft.recurring.OccurrenceRepository
import dev.imagh.pft.recurring.OccurrenceState
import dev.imagh.pft.recurring.RecurringCatchUp
import dev.imagh.pft.recurring.RecurringRule
import dev.imagh.pft.recurring.RecurringRuleDraft
import dev.imagh.pft.recurring.RecurringStores
import dev.imagh.pft.recurring.RuleKind
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.schedule.Frequency
import dev.imagh.pft.recurring.schedule.RecurrenceSchedule
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.util.concurrent.atomic.AtomicInteger

/**
 * Recurring catch-up through the real stack (slice E E3): `RecurringCatchUp`, `TransactionService` and the audited
 * writer over the Room repositories and in-memory SQLite, zone `Asia/Kolkata`, today fixed at 8 Dec 2026.
 *
 * The rule is a monthly AUTO expense starting 1 Oct 2026, so one run owes three dates (1 Oct, 1 Nov, 1 Dec). Every
 * claim is made on **rows**: how many transactions, lines, occurrences and audit entries exist after, never how
 * often something was called. The failure tests inject the fault at a real boundary (a failing audit append, an
 * occurrence row the catch-up cannot see) **after** the date's transaction was written.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RoomRecurringIntegrationTest {
    private val database = TestDatabase.create()
    private val audit = FailingOccurrenceAudit(RoomAuditLog(database.auditDao()))
    private val kit = RoomTestKit(database, auditLog = audit)
    private val world = QueryWorld(kit)
    private val today = LocalDate.of(2026, 12, 8)
    private val zone = RoomTestKit.ZONE
    private val october = LocalDate.of(2026, 10, 1)
    private val november = LocalDate.of(2026, 11, 1)
    private val december = LocalDate.of(2026, 12, 1)

    @After
    fun closeDatabase() = database.close()

    /** Appends to the real log, except that the [failAt]th occurrence entry fails (once: later ones go through). */
    private class FailingOccurrenceAudit(
        private val real: AuditLog,
    ) : AuditLog {
        private val seen = AtomicInteger()

        /** The 1-based number of the occurrence audit append that throws; null means none does. */
        @Volatile
        var failAt: Int? = null

        override suspend fun append(entry: AuditEntry) {
            if (entry.entityType == "recurring_occurrence" && seen.incrementAndGet() == failAt) {
                error("audit append failed")
            }
            real.append(entry)
        }
    }

    /** The occurrence store as a run sees it when another run wrote since: [forRule] shows no row at all. */
    private class StaleOccurrences(
        private val real: OccurrenceRepository,
        private val shown: suspend () -> List<Occurrence>,
    ) : OccurrenceRepository by real {
        override suspend fun forRule(ruleId: RecurringRuleId) = shown()
    }

    private suspend fun start() = world.start()

    private suspend fun rule(
        mode: RuleMode = RuleMode.AUTO,
        start: LocalDate = october,
    ): RecurringRule =
        kit.recurring.create(
            RecurringRuleDraft(
                name = "Rent",
                kind = RuleKind.RECURRING,
                type = TransactionType.EXPENSE,
                amount = Paise(RENT),
                accountId = world.bank.meta.id,
                toAccountId = null,
                categoryId = world.groceries.meta.id,
                tagIds = emptySet(),
                schedule = RecurrenceSchedule(Frequency.MONTHLY, 1, start, null, null),
                mode = mode,
            ),
            today,
        )

    private suspend fun catchUp() = kit.recurringCatchUp.catchUp(today, zone)

    /** A catch-up over [stores] and the production ledger services. */
    private fun catchUpWith(stores: RecurringStores) =
        RecurringCatchUp(kit.runner, kit.writer, stores, kit.transactions, kit.transfers, kit.loanLinks)

    private fun count(table: String): Int =
        database.openHelper.writableDatabase.query("SELECT COUNT(*) FROM $table").use {
            it.moveToFirst()
            it.getInt(0)
        }

    private fun auditCount(type: String): Int =
        database.openHelper.writableDatabase.query("SELECT COUNT(*) FROM audit_entry WHERE entity_type = '$type'").use {
            it.moveToFirst()
            it.getInt(0)
        }

    /** Row counts of what one date adds: transactions, lines, occurrences and the audit entries of each. */
    private fun counts() =
        listOf(
            count("ledger_transaction"),
            count("transaction_line"),
            count("recurring_occurrence"),
            auditCount("ledger_transaction"),
            auditCount("transaction_line"),
            auditCount("recurring_occurrence"),
        )

    private suspend fun monthEntries(month: YearMonth) =
        kit.transactionQueries
            .month(month, zone)
            .entries
            .filterIsInstance<LedgerEntry.Single>()

    private fun startOfDayMs(date: LocalDate) = TimeWindow.ofDates(date, date, zone).startMs

    @Test
    fun `catch-up writes a transaction, its line and an occurrence for each due date, as recurring and unverified`() =
        runSuspending {
            start()
            val rule = rule()

            val result = catchUp()

            result shouldBe CatchUpResult(created = 3, pending = 0, blocked = 0, failedRules = 0)
            counts() shouldBe listOf(3, 3, 3, 3, 3, 3)
            val written =
                listOf(october, november, december).map { date ->
                    monthEntries(YearMonth.from(date)).single().also { entry ->
                        entry.transaction.source shouldBe TxnSource.RECURRING
                        entry.transaction.state shouldBe TxnState.UNVERIFIED
                        entry.transaction.amount shouldBe Paise(RENT)
                        entry.transaction.accountId shouldBe world.bank.meta.id
                        entry.transaction.occurredAt shouldBe Instant.ofEpochMilli(startOfDayMs(date))
                        entry.lines.single().amount shouldBe Paise(RENT)
                        entry.lines.single().categoryId shouldBe world.groceries.meta.id
                    }
                }
            val occurrences = kit.occurrenceRepository.forRule(rule.meta.id)
            occurrences.map { it.dueDate to it.state } shouldContainExactlyInAnyOrder
                listOf(
                    october to OccurrenceState.CREATED,
                    november to OccurrenceState.CREATED,
                    december to OccurrenceState.CREATED,
                )
            // Each occurrence points at the transaction of its own date, and that transaction was audited as a
            // recurring CREATE.
            occurrences.associate { it.dueDate to it.transactionId } shouldBe
                listOf(october, november, december)
                    .zip(written)
                    .associate { (date, entry) -> date to entry.transaction.meta.id }
            written.forEach { entry ->
                val trail = kit.trailOf("ledger_transaction", entry.transaction.meta.id.value)
                trail.map { it.action to it.source } shouldBe listOf(AuditAction.CREATE to AuditSource.RECURRING)
            }
        }

    @Test
    fun `generated transactions are in spendingBetween and an AUTO budget counts them`() =
        runSuspending {
            start()
            val budget =
                kit.budgets.create(
                    BudgetDraft(
                        "Groceries",
                        BudgetSchedule(PeriodType.MONTHLY, december),
                        Paise(BUDGET_LIMIT),
                        BudgetCounting.Auto(BudgetScope(setOf(world.groceries.meta.id))),
                    ),
                )
            rule()

            catchUp()

            val spending = kit.spendingQueries.spendingBetween(TimeWindow.ofDates(october, today, zone))
            spending.map { it.transaction.source } shouldBe List(3) { TxnSource.RECURRING }
            spending.map { it.transaction.occurredAt }.toSet() shouldBe
                setOf(october, november, december).map { Instant.ofEpochMilli(startOfDayMs(it)) }.toSet()
            // The December period holds one generated rent, and the budget counts exactly that one.
            val summary = kit.budgetProgress.overview(today, zone).single { it.budget.meta.id == budget.meta.id }
            summary.progress.spent shouldBe Paise(RENT)
            summary.progress.remaining shouldBe Paise(BUDGET_LIMIT - RENT)
        }

    @Test
    fun `a second run writes no row`() =
        runSuspending {
            start()
            rule()
            catchUp()
            val before = counts()

            val second = catchUp()

            second shouldBe CatchUpResult(created = 0, pending = 0, blocked = 0, failedRules = 0)
            counts() shouldBe before
            counts() shouldBe listOf(3, 3, 3, 3, 3, 3)
        }

    @Test
    fun `a CONFIRM rule writes only waiting occurrences and no transaction`() =
        runSuspending {
            start()
            val rule = rule(RuleMode.CONFIRM)

            val result = catchUp()

            result shouldBe CatchUpResult(created = 0, pending = 3, blocked = 0, failedRules = 0)
            counts() shouldBe listOf(0, 0, 3, 0, 0, 3)
            kit.occurrenceRepository.forRule(rule.meta.id).map { it.state to it.transactionId } shouldBe
                List(3) { OccurrenceState.PENDING to null }
        }

    @Test
    fun `two catch-ups launched together leave exactly one transaction and one occurrence per date`() =
        runSuspending {
            start()
            val rule = rule()

            val results =
                withContext(Dispatchers.Default) {
                    listOf(async { catchUp() }, async { catchUp() }).awaitAll()
                }

            counts() shouldBe listOf(3, 3, 3, 3, 3, 3)
            kit.occurrenceRepository.forRule(rule.meta.id).map { it.dueDate } shouldContainExactlyInAnyOrder
                listOf(october, november, december)
            results.sumOf { it.created } shouldBe 3
            results.sumOf { it.failedRules } shouldBe 0
            listOf(october, november, december).forEach { monthEntries(YearMonth.from(it)) shouldHaveSize 1 }
        }

    @Test
    fun `two catch-ups that both read no rows before either writes still leave one row per date`() =
        runSuspending {
            start()
            val rule = rule()
            // Both runs read the (empty) occurrence list first, so each believes all three dates are missing: the
            // worst case of two runs racing. The date's own transaction then finds the other run's row and leaves it.
            val arrived = AtomicInteger()
            val bothRead = CompletableDeferred<Unit>()
            val staleEmpty: suspend () -> List<Occurrence> = {
                val before = kit.occurrenceRepository.forRule(rule.meta.id)
                if (arrived.incrementAndGet() == 2) bothRead.complete(Unit)
                withTimeout(GATE_TIMEOUT_MS) { bothRead.await() }
                before
            }
            val stale = StaleOccurrences(kit.occurrenceRepository, staleEmpty)
            val stores = RecurringStores(kit.recurringRuleRepository, stale)
            val racing = catchUpWith(stores)

            val results =
                withContext(Dispatchers.Default) {
                    listOf(async { racing.catchUp(today, zone) }, async { racing.catchUp(today, zone) }).awaitAll()
                }

            counts() shouldBe listOf(3, 3, 3, 3, 3, 3)
            results.sumOf { it.created } shouldBe 3
            results.sumOf { it.failedRules } shouldBe 0
        }

    @Test
    fun `a failing audit write leaves no transaction and no occurrence for that date, and the next run fills it`() =
        runSuspending {
            start()
            val rule = rule()
            // The second occurrence entry (1 Nov) fails after that date's transaction and line were written
            // and audited.
            audit.failAt = 2

            val first = catchUp()

            first shouldBe CatchUpResult(created = 1, pending = 0, blocked = 0, failedRules = 1)
            counts() shouldBe listOf(1, 1, 1, 1, 1, 1)
            monthEntries(YearMonth.from(october)) shouldHaveSize 1
            monthEntries(YearMonth.from(november)) shouldHaveSize 0
            monthEntries(YearMonth.from(december)) shouldHaveSize 0
            kit.occurrenceRepository.forRule(rule.meta.id).map { it.dueDate } shouldBe listOf(october)

            val retry = catchUp()

            retry shouldBe CatchUpResult(created = 2, pending = 0, blocked = 0, failedRules = 0)
            counts() shouldBe listOf(3, 3, 3, 3, 3, 3)
            listOf(october, november, december).forEach { monthEntries(YearMonth.from(it)) shouldHaveSize 1 }
        }

    @Test
    fun `a row that already holds the rule and date under another id rolls that date back, never a duplicate`() =
        runSuspending {
            start()
            val rule = rule(start = december)
            // A row for (rule, 1 Dec) under an id the catch-up does not derive; the run is shown no rows, so it
            // believes 1 Dec is missing, writes the transaction, and only the unique index refuses the occurrence.
            kit.writer.create(kit.occurrenceRepository, OccurrenceId("other-device-row")) { meta ->
                Occurrence(meta, rule.meta.id, december, OccurrenceState.SKIPPED, null)
            }
            val before = counts()
            val stale = StaleOccurrences(kit.occurrenceRepository) { emptyList() }
            val racing =
                RecurringCatchUp(
                    kit.runner,
                    kit.writer,
                    RecurringStores(kit.recurringRuleRepository, stale),
                    kit.transactions,
                    kit.transfers,
                    kit.loanLinks,
                )

            val result = racing.catchUp(today, zone)

            result shouldBe CatchUpResult(created = 0, pending = 0, blocked = 0, failedRules = 1)
            counts() shouldBe before
            counts() shouldBe listOf(0, 0, 1, 0, 0, 1)
            monthEntries(YearMonth.from(december)) shouldHaveSize 0
            kit.occurrenceRepository
                .forRule(rule.meta.id)
                .single()
                .state shouldBe OccurrenceState.SKIPPED
        }

    @Test
    fun `a second occurrence for the same rule and due date is refused by the unique index`() =
        runSuspending {
            start()
            val rule = rule()
            catchUp()
            val before = counts()

            shouldThrow<SQLiteConstraintException> {
                kit.writer.create(kit.occurrenceRepository, OccurrenceId("a-second-row")) { meta ->
                    Occurrence(meta, rule.meta.id, november, OccurrenceState.PENDING, null)
                }
            }

            counts() shouldBe before
        }

    private companion object {
        const val RENT = 1_500_00L
        const val BUDGET_LIMIT = 8_000_00L
        const val GATE_TIMEOUT_MS = 30_000L
    }
}
