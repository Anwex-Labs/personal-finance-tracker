package dev.imagh.pft.app.data

import android.database.sqlite.SQLiteConstraintException
import dev.imagh.pft.app.data.QueryWorld.Companion.ist
import dev.imagh.pft.app.data.QueryWorld.Companion.rs
import dev.imagh.pft.app.data.budget.BudgetTransactionEntity
import dev.imagh.pft.app.data.transaction.LedgerTransactionEntity
import dev.imagh.pft.app.data.transaction.RoomTransactionRepository
import dev.imagh.pft.app.data.transaction.TransactionDao
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.runSuspending
import dev.imagh.pft.budget.BudgetCounting
import dev.imagh.pft.budget.BudgetDraft
import dev.imagh.pft.budget.period.BudgetSchedule
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.goal.GoalDraft
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.ids.GoalId
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.ledger.loan.LoanDraft
import dev.imagh.pft.ledger.query.LedgerEntry
import dev.imagh.pft.ledger.query.TimeWindow
import dev.imagh.pft.ledger.query.TransactionFilter
import dev.imagh.pft.ledger.transaction.Direction
import dev.imagh.pft.ledger.transaction.LineDraft
import dev.imagh.pft.ledger.transaction.TransactionDraft
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.TransactionWithLines
import dev.imagh.pft.ledger.transaction.TransferDraft
import dev.imagh.pft.ledger.tx.TransactionRunner
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.money.Paise
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.YearMonth

/**
 * [RoomTransactionRepository] and the transaction reads through the real stack (slice D D3b, plan BD16): a
 * transaction's `budget_transaction` rows are written with its row in one Room transaction, replaced on an
 * edit, kept by delete and restore, and **every** read path that builds a `LedgerTransaction` fills `budgetIds`
 * (a path that forgets them would let a form edit, which passes the full set it read, silently drop the
 * assignments). Each read path has its own test. Rows are read back with plain SQL, never through the code
 * under test.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RoomTransactionRepositoryTest {
    private val database = TestDatabase.create()
    private val kit = RoomTestKit(database)
    private val w = QueryWorld(kit)
    private val goa get() = checkNotNull(goaBudget)
    private val wedding get() = checkNotNull(weddingBudget)
    private var goaBudget: BudgetId? = null
    private var weddingBudget: BudgetId? = null

    @After
    fun closeDatabase() = database.close()

    /** The household, and two MANUAL budgets ("Goa trip" and "Wedding"), through the real services. */
    private suspend fun start() {
        w.start()
        goaBudget = manual("Goa trip")
        weddingBudget = manual("Wedding")
    }

    private suspend fun manual(name: String): BudgetId =
        kit.budgets
            .create(
                BudgetDraft(
                    name,
                    BudgetSchedule(PeriodType.NONE, LocalDate.of(2026, 11, 1)),
                    Paise(rs(5_000)),
                    BudgetCounting.Manual,
                ),
            ).meta.id

    private suspend fun spend(
        budgets: Set<BudgetId>?,
        day: Int = 3,
        title: String = "Taxi",
    ): TransactionWithLines =
        kit.transactions.create(
            TransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Paise(rs(100)),
                occurredAt = ist(2026, 11, day),
                accountId = w.bank.meta.id,
                title = title,
                lines = listOf(LineDraft(amount = Paise(rs(100)), categoryId = null)),
                budgetIds = budgets,
            ),
        )

    /** The `budget_id`s stored for [transaction], read with plain SQL (never through the code under test). */
    private fun links(transaction: String): Set<String> =
        database.openHelper.writableDatabase
            .query("SELECT budget_id FROM budget_transaction WHERE transaction_id = ?", arrayOf<Any?>(transaction))
            .use { c -> generateSequence { if (c.moveToNext()) c.getString(0) else null }.toSet() }

    private fun count(table: String): Int =
        database.openHelper.writableDatabase.query("SELECT COUNT(*) FROM $table").use {
            it.moveToFirst()
            it.getInt(0)
        }

    private fun LedgerEntry.budgets() = (this as LedgerEntry.Single).transaction.budgetIds

    // Writing ------------------------------------------------------------------------------------

    @Test
    fun `a created expense stores its budget rows with the transaction and reads them back`() =
        runSuspending {
            start()

            val saved = spend(setOf(wedding, goa))

            links(saved.id()) shouldBe setOf(goa.value, wedding.value)
            kit.transactionRepository.get(saved.transaction.meta.id)!!.budgetIds shouldBe setOf(goa, wedding)
            saved.transaction.budgetIds shouldBe setOf(goa, wedding)
        }

    @Test
    fun `an expense with no budgets stores no budget rows`() =
        runSuspending {
            start()

            val none = spend(null)
            val empty = spend(emptySet(), day = 4)

            count("budget_transaction") shouldBe 0
            kit.transactionRepository.get(none.transaction.meta.id)!!.budgetIds shouldBe emptySet()
            kit.transactionRepository.get(empty.transaction.meta.id)!!.budgetIds shouldBe emptySet()
        }

    @Test
    fun `an edit replaces the budget rows, adding one and removing another`() =
        runSuspending {
            start()
            val third = manual("Rent")
            val saved = spend(setOf(goa, wedding))
            val other = spend(setOf(goa), day = 4)

            kit.transactions.edit(saved.transaction.meta.id, draftOf(saved, setOf(wedding, third)))

            links(saved.id()) shouldBe setOf(wedding.value, third.value)
            kit.transactionRepository.get(saved.transaction.meta.id)!!.budgetIds shouldBe setOf(wedding, third)
            // Another transaction's rows are untouched.
            links(other.id()) shouldBe setOf(goa.value)
        }

    @Test
    fun `an edit that passes null keeps the rows, so a title-only edit never drops an assignment`() =
        runSuspending {
            start()
            val saved = spend(setOf(goa, wedding))

            val edited = kit.transactions.edit(saved.transaction.meta.id, draftOf(saved, null).copy(title = "Renamed"))

            edited.transaction.title shouldBe "Renamed"
            links(saved.id()) shouldBe setOf(goa.value, wedding.value)
            kit.transactionRepository.get(saved.transaction.meta.id)!!.budgetIds shouldBe setOf(goa, wedding)
        }

    @Test
    fun `an edit that passes an empty set removes every row`() =
        runSuspending {
            start()
            val saved = spend(setOf(goa, wedding))

            kit.transactions.edit(saved.transaction.meta.id, draftOf(saved, emptySet()))

            links(saved.id()) shouldBe emptySet()
            kit.transactionRepository.get(saved.transaction.meta.id)!!.budgetIds shouldBe emptySet()
        }

    @Test
    fun `delete and restore leave the rows in place and the budgets come back with the transaction`() =
        runSuspending {
            start()
            val saved = spend(setOf(goa, wedding))
            val id = saved.transaction.meta.id

            kit.transactions.delete(id)
            links(saved.id()) shouldBe setOf(goa.value, wedding.value)
            kit.transactionRepository.get(id)!!.budgetIds shouldBe setOf(goa, wedding)

            kit.transactions.restore(id)
            links(saved.id()) shouldBe setOf(goa.value, wedding.value)
            kit.transactions
                .get(id)!!
                .transaction.budgetIds shouldBe setOf(goa, wedding)
        }

    @Test
    fun `a deleted budget is still listed on the transaction that was assigned to it (tombstone semantics)`() =
        runSuspending {
            start()
            val saved = spend(setOf(goa, wedding))

            kit.budgets.delete(goa)

            links(saved.id()) shouldBe setOf(goa.value, wedding.value)
            kit.transactionRepository.get(saved.transaction.meta.id)!!.budgetIds shouldBe setOf(goa, wedding)
        }

    @Test
    fun `a transfer's legs have no budget rows`() =
        runSuspending {
            start()

            kit.transfers.create(
                TransferDraft(w.bank.meta.id, w.savings.meta.id, Paise(rs(500)), ist(2026, 11, 5)),
            )

            count("budget_transaction") shouldBe 0
        }

    // All or nothing -------------------------------------------------------------------------------

    @Test
    fun `an insert whose budget rows fail leaves no transaction row, and a retry succeeds once`() =
        runSuspending {
            start()
            val template = w.row("t-seed", ist(2026, 11, 6))
            val fresh = template.copy(meta = template.meta.copy(id = TransactionId("t-new")))
            val before = count("ledger_transaction")

            // The row goes in first, then the budget row fails its foreign key: both must roll back together.
            shouldThrow<SQLiteConstraintException> {
                kit.transactionRepository.insert(fresh.copy(budgetIds = setOf(BudgetId("ghost-budget"))))
            }

            count("ledger_transaction") shouldBe before
            kit.transactionRepository.get(fresh.meta.id) shouldBe null
            kit.transactionRepository.insert(fresh.copy(budgetIds = setOf(goa)))
            count("ledger_transaction") shouldBe before + 1
            links("t-new") shouldBe setOf(goa.value)
        }

    @Test
    fun `an update whose budget rows fail leaves the row and the rows as they were`() =
        runSuspending {
            start()
            val saved = spend(setOf(goa))
            val stored = kit.transactionRepository.get(saved.transaction.meta.id)!!

            shouldThrow<SQLiteConstraintException> {
                kit.transactionRepository.update(
                    stored.copy(title = "Changed", budgetIds = setOf(goa, BudgetId("ghost-budget"))),
                )
            }

            kit.transactionRepository.get(stored.meta.id) shouldBe stored
            links(saved.id()) shouldBe setOf(goa.value)
        }

    @Test
    fun `an update of a transaction that was never stored fails with a message naming the kind, and writes no rows`() =
        runSuspending {
            start()
            val template = w.row("t-seed", ist(2026, 11, 6))
            val ghost = template.copy(meta = template.meta.copy(id = TransactionId("t-never-stored-secret")))
            val before = count("budget_transaction")

            val error = shouldThrow<IllegalStateException> { kit.transactionRepository.update(ghost) }

            (error.message ?: "").contains("ledger_transaction") shouldBe true
            (error.message ?: "").contains("secret") shouldBe false
            count("budget_transaction") shouldBe before
            kit.transactionRepository.get(ghost.meta.id) shouldBe null
        }

    // The production wiring -------------------------------------------------------------------------

    @Test
    fun `the app's wiring refuses a scope-counted and an archived budget, and writes nothing`() =
        runSuspending {
            start()
            val auto =
                kit.budgets
                    .create(
                        BudgetDraft(
                            "Food",
                            BudgetSchedule(PeriodType.NONE, LocalDate.of(2026, 11, 1)),
                            Paise(rs(5_000)),
                            BudgetCounting.Auto(),
                        ),
                    ).meta.id
            val archived = manual("Old trip")
            kit.budgets.archive(archived)
            val transactions = count("ledger_transaction")
            val links = count("budget_transaction")
            val audit = count("audit_entry")

            shouldThrow<LedgerError.NotAssignable> { spend(setOf(auto)) }
            shouldThrow<LedgerError.Archived> { spend(setOf(goa, archived)) }.what shouldBe "budget"

            count("ledger_transaction") shouldBe transactions
            count("budget_transaction") shouldBe links
            count("audit_entry") shouldBe audit
        }

    // Every read path fills budgetIds --------------------------------------------------------------

    @Test
    fun `get fills the budgets, and getLive too`() =
        runSuspending {
            start()
            val saved = spend(setOf(goa, wedding))

            kit.transactionRepository.get(saved.transaction.meta.id)!!.budgetIds shouldBe setOf(goa, wedding)
            kit.transactionRepository.getLive(saved.transaction.meta.id)!!.budgetIds shouldBe setOf(goa, wedding)
        }

    @Test
    fun `legsOfGroup fills the budgets of each leg it returns`() =
        runSuspending {
            start()
            val out = w.row("leg-out", ist(2026, 11, 5), type = TransactionType.TRANSFER, group = "g-1")
            val into =
                w.row(
                    "leg-in",
                    ist(2026, 11, 5),
                    account = w.savings,
                    type = TransactionType.TRANSFER,
                    direction = Direction.IN,
                    group = "g-1",
                )
            // A leg never has budgets through the service; the repository still reads whatever is stored.
            kit.transactionRepository.update(out.copy(budgetIds = setOf(goa)))
            kit.transactionRepository.update(into.copy(budgetIds = setOf(goa, wedding)))

            kit.transactionRepository
                .legsOfGroup("g-1")
                .associate { it.meta.id.value to it.budgetIds } shouldBe
                mapOf("leg-out" to setOf(goa), "leg-in" to setOf(goa, wedding))
        }

    @Test
    fun `month fills the budgets of each expense and none for the others`() =
        runSuspending {
            start()
            val a = spend(setOf(goa), day = 3)
            val b = spend(setOf(goa, wedding), day = 4)
            val c = spend(null, day = 5)

            val entries = kit.transactionQueries.month(YearMonth.of(2026, 11), kit.zone, TransactionFilter()).entries

            entries.associate {
                (it as LedgerEntry.Single)
                    .transaction.meta.id.value to it.budgets()
            } shouldBe
                mapOf(a.id() to setOf(goa), b.id() to setOf(goa, wedding), c.id() to emptySet())
        }

    @Test
    fun `search fills the budgets, with a filter that matches only some rows`() =
        runSuspending {
            start()
            val hit = spend(setOf(goa, wedding), day = 3, title = "Needle taxi")
            spend(setOf(goa), day = 4, title = "Plain bus")

            val found = kit.transactionQueries.search(TransactionFilter(text = "needle"), kit.zone).entries

            found.map {
                (it as LedgerEntry.Single)
                    .transaction.meta.id.value
            } shouldBe listOf(hit.id())
            found.single().budgets() shouldBe setOf(goa, wedding)
        }

    @Test
    fun `recent fills the budgets of the rows it keeps, past the cut`() =
        runSuspending {
            start()
            spend(setOf(goa), day = 3)
            val middle = spend(setOf(wedding), day = 4)
            val newest = spend(setOf(goa, wedding), day = 5)

            val recent = kit.transactionQueries.recent(2)

            recent.map {
                (it as LedgerEntry.Single)
                    .transaction.meta.id.value
            } shouldBe
                listOf(newest.id(), middle.id())
            recent.map { it.budgets() } shouldBe listOf(setOf(goa, wedding), setOf(wedding))
        }

    @Test
    fun `spendingBetween fills the budgets of the expenses in the window only`() =
        runSuspending {
            start()
            val inside = spend(setOf(goa, wedding), day = 10)
            spend(setOf(goa), day = 20)

            val window = TimeWindow(ist(2026, 11, 9).toEpochMilli(), ist(2026, 11, 11).toEpochMilli())
            val spent = kit.spendingQueries.spendingBetween(window)

            spent.map { it.transaction.meta.id.value } shouldBe listOf(inside.id())
            spent.single().transaction.budgetIds shouldBe setOf(goa, wedding)
        }

    @Test
    fun `linkedToLoan fills the budgets of an EMI and of a converted purchase, both read back`() =
        runSuspending {
            start()
            val loan = newLoan("HDFC Bank")
            val emi = spend(setOf(goa), title = "EMI")
            val purchase = spend(setOf(goa, wedding), title = "Phone")
            kit.loanLinks.linkEmi(emi.transaction.meta.id, loan)
            kit.loanLinks.markConverted(purchase.transaction.meta.id, loan)

            val read = kit.transactionRepository.linkedToLoan(loan)

            read.associate { it.meta.id.value to it.budgetIds } shouldBe
                mapOf(emi.id() to setOf(goa), purchase.id() to setOf(goa, wedding))
            read.associate { it.meta.id.value to (it.loanId to it.neutralisedByLoanId) } shouldBe
                mapOf(emi.id() to (loan to null), purchase.id() to (null to loan))
        }

    @Test
    fun `linkedToLoan leaves out deleted, unlinked and other loans' rows, and ignores the loan's own state`() =
        runSuspending {
            start()
            val loan = newLoan("HDFC Bank")
            val other = newLoan("ICICI Bank")
            val kept = spend(setOf(goa), title = "EMI 1")
            val gone = spend(setOf(goa), title = "EMI 2")
            val ofOther = spend(null, title = "Other loan")
            val freed = spend(null, title = "Freed")
            spend(null, title = "Never linked")
            kit.loanLinks.linkEmi(kept.transaction.meta.id, loan)
            kit.loanLinks.linkEmi(gone.transaction.meta.id, loan)
            kit.loanLinks.linkEmi(ofOther.transaction.meta.id, other)
            kit.loanLinks.linkEmi(freed.transaction.meta.id, loan)
            kit.loanLinks.unlink(freed.transaction.meta.id)
            kit.transactions.delete(gone.transaction.meta.id)

            kit.transactionRepository.linkedToLoan(loan).map { it.meta.id.value } shouldBe listOf(kept.id())
            kit.transactionRepository.linkedToLoan(other).map { it.meta.id.value } shouldBe listOf(ofOther.id())

            // A deleted loan's links stay until they are cleared (plan §12 Q7).
            kit.loans.delete(loan)
            kit.transactionRepository.linkedToLoan(loan).map { it.meta.id.value } shouldBe listOf(kept.id())
            kit.transactions.restore(gone.transaction.meta.id)
            kit.transactionRepository
                .linkedToLoan(loan)
                .map { it.meta.id.value }
                .toSet() shouldBe setOf(kept.id(), gone.id())
        }

    @Test
    fun `linkedToLoan of a loan with nothing linked is empty`() =
        runSuspending {
            start()
            spend(null)

            kit.transactionRepository.linkedToLoan(newLoan("HDFC Bank")).shouldBeEmpty()
        }

    @Test
    fun `linkedToGoal fills the budgets of each contribution, a transfer as its incoming leg`() =
        runSuspending {
            start()
            val goal = newGoal("Trip fund")
            val taxi = spend(setOf(goa), title = "Taxi")
            val hall = spend(setOf(goa, wedding), title = "Hall")
            val plain = spend(null, title = "Plain")
            val transfer =
                kit.transfers.create(
                    TransferDraft(w.bank.meta.id, w.card.meta.id, Paise(rs(100)), ist(2026, 11, 3), title = "Save"),
                )
            listOf(taxi, hall, plain, transfer.out).forEach { kit.goalLinks.link(it.transaction.meta.id, goal) }

            val read = kit.transactionRepository.linkedToGoal(goal)

            read.associate { it.meta.id.value to it.budgetIds } shouldBe
                mapOf(
                    taxi.id() to setOf(goa),
                    hall.id() to setOf(goa, wedding),
                    plain.id() to emptySet(),
                    transfer.into.id() to emptySet(),
                )
            read.map { it.goalId }.toSet() shouldBe setOf(goal)
        }

    @Test
    fun `linkedToGoal leaves out deleted, unlinked and other goals' rows, and ignores the goal's own state`() =
        runSuspending {
            start()
            val goal = newGoal("Trip fund")
            val other = newGoal("Car")
            val kept = spend(setOf(goa), title = "Kept")
            val gone = spend(setOf(goa), title = "Gone")
            val ofOther = spend(setOf(wedding), title = "Other goal")
            val freed = spend(null, title = "Freed")
            spend(null, title = "Never linked")
            listOf(kept, gone, freed).forEach { kit.goalLinks.link(it.transaction.meta.id, goal) }
            kit.goalLinks.link(ofOther.transaction.meta.id, other)
            kit.goalLinks.unlink(freed.transaction.meta.id)
            kit.transactions.delete(gone.transaction.meta.id)

            kit.transactionRepository.linkedToGoal(goal).map { it.meta.id.value } shouldBe listOf(kept.id())
            kit.transactionRepository.linkedToGoal(other).map { it.meta.id.value to it.budgetIds } shouldBe
                listOf(ofOther.id() to setOf(wedding))

            // A deleted goal's contributions keep their link (plan §12 Q7).
            kit.goals.delete(goal)
            kit.transactionRepository.linkedToGoal(goal).map { it.meta.id.value } shouldBe listOf(kept.id())
        }

    @Test
    fun `linkedToGoal of a goal with nothing linked is empty`() =
        runSuspending {
            start()
            spend(null)

            kit.transactionRepository.linkedToGoal(newGoal("Trip fund")).shouldBeEmpty()
        }

    @Test
    fun `linkedToGoal reads the rows and their budget rows inside one transaction`() =
        runSuspending {
            start()
            val goal = newGoal("Trip fund")
            kit.goalLinks.link(spend(setOf(goa)).transaction.meta.id, goal)
            var open = false
            val reads = mutableListOf<Pair<String, Boolean>>()
            val runner =
                object : TransactionRunner {
                    override suspend fun <T> inTransaction(block: suspend () -> T): T {
                        open = true
                        return try {
                            block()
                        } finally {
                            open = false
                        }
                    }
                }
            val dao =
                object : TransactionDao by database.transactionDao() {
                    override suspend fun linkedToGoal(goalId: String): List<LedgerTransactionEntity> {
                        reads.add("rows" to open)
                        return database.transactionDao().linkedToGoal(goalId)
                    }

                    override suspend fun budgetLinksLinkedToGoal(goalId: String): List<BudgetTransactionEntity> {
                        reads.add("budgets" to open)
                        return database.transactionDao().budgetLinksLinkedToGoal(goalId)
                    }
                }

            RoomTransactionRepository(dao, runner).linkedToGoal(goal)

            reads shouldBe listOf("rows" to true, "budgets" to true)
        }

    @Test
    fun `a read of nothing stays empty`() =
        runSuspending {
            start()

            kit.spendingQueries.spendingBetween(TimeWindow.ALL).shouldBeEmpty()
            kit.transactionQueries.recent(5).shouldBeEmpty()
        }

    private suspend fun newGoal(name: String): GoalId =
        kit.goals
            .create(GoalDraft(name, Paise(rs(50_000))))
            .meta.id

    private suspend fun newLoan(lender: String) =
        kit.loans
            .create(LoanDraft(lender, emiAmount = Paise(rs(2_500)), firstEmiDate = LocalDate.of(2026, 12, 5)))
            .meta.id

    private fun draftOf(
        saved: TransactionWithLines,
        budgets: Set<BudgetId>?,
    ) = with(saved.transaction) {
        TransactionDraft(
            type,
            amount,
            occurredAt,
            accountId,
            title,
            description,
            bankRef,
            saved.lines.map { LineDraft(it.meta.id, it.amount, it.categoryId, it.tagIds, it.note) },
            budgets,
        )
    }
}
