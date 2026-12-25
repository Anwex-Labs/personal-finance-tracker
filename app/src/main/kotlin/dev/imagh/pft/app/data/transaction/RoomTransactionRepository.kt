package dev.imagh.pft.app.data.transaction

import dev.imagh.pft.app.data.budget.BudgetTransactionEntity
import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.ids.GoalId
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.ledger.transaction.LedgerTransaction
import dev.imagh.pft.ledger.transaction.TransactionRepository
import dev.imagh.pft.ledger.tx.TransactionRunner

/**
 * The Room implementation of core's [TransactionRepository]. A transaction is two kinds of rows: its
 * `ledger_transaction` row and one `budget_transaction` row per budget it is assigned to (plan BD16). This
 * repository writes both **in one Room transaction** ([runner]; it nests inside the service's own), so a bad
 * budget id leaves neither the transaction nor a partial assignment set behind, even when a caller uses the
 * repository outside a service transaction. [update] replaces the assignment set: it deletes the
 * transaction's rows and inserts the new ones, because join rows are not entities (the audited `budget_ids`
 * diff is the record of the change, data-model.md). Delete and restore are updates of the row's meta, so they
 * rewrite the same set unchanged.
 *
 * It does not extend `RoomEntityRepository`: the shared base maps one row to one model, and a transaction needs
 * its budgets to be complete. **Every read fills `budgetIds`** ([get], [getLive], [legsOfGroup], [linkedToLoan],
 * [linkedToGoal], and the month, search, recent and spending reads in [RoomTransactionQueries]): a read that
 * forgot them would let an edit, which passes back what it read, silently drop the assignments. It keeps the
 * base's no-row guard, [update] failing when no row matched, with a message that names the kind only.
 *
 * Holds no business logic: which budgets a transaction may take is core's (`TransactionLines`).
 */
class RoomTransactionRepository(
    private val transactionDao: TransactionDao,
    private val runner: TransactionRunner,
) : TransactionRepository {
    override val entityType = "ledger_transaction"

    override suspend fun get(id: TransactionId): LedgerTransaction? =
        transactionDao.byId(id.value)?.let { withBudgets(listOf(it)).single() }

    override suspend fun getLive(id: TransactionId): LedgerTransaction? = get(id)?.takeUnless { it.meta.isDeleted }

    override suspend fun insert(entity: LedgerTransaction) {
        runner.inTransaction {
            transactionDao.insert(LedgerTransactionMapper.toRow(entity))
            insertBudgets(entity)
        }
    }

    override suspend fun update(entity: LedgerTransaction) {
        runner.inTransaction {
            // The message names the kind only, never the id or any value.
            check(
                transactionDao.update(LedgerTransactionMapper.toRow(entity)) == 1,
            ) { "No stored $entityType to update" }
            transactionDao.deleteBudgetLinksOf(entity.meta.id.value)
            insertBudgets(entity)
        }
    }

    override suspend fun isAccountInUse(id: AccountId): Boolean = transactionDao.isAccountUsed(id.value)

    override suspend fun legsOfGroup(groupId: String): List<LedgerTransaction> =
        withBudgets(transactionDao.byTransferGroup(groupId))

    override suspend fun linkedToLoan(id: LoanId): List<LedgerTransaction> =
        // One snapshot for the rows and their budget rows, both by the same bound predicate.
        runner.inTransaction {
            LedgerTransactionMapper.toModels(
                transactionDao.linkedToLoan(id.value),
                transactionDao.budgetLinksLinkedToLoan(id.value),
            )
        }

    override suspend fun linkedToGoal(id: GoalId): List<LedgerTransaction> =
        // One snapshot for the rows and their budget rows, both by the same bound predicate.
        runner.inTransaction {
            LedgerTransactionMapper.toModels(
                transactionDao.linkedToGoal(id.value),
                transactionDao.budgetLinksLinkedToGoal(id.value),
            )
        }

    private suspend fun insertBudgets(transaction: LedgerTransaction) {
        if (transaction.budgetIds.isEmpty()) return
        transactionDao.insertBudgetLinks(
            transaction.budgetIds.map { BudgetTransactionEntity(it.value, transaction.meta.id.value) },
        )
    }

    /** [rows] as transactions, each with its budgets from one query (never one per row). */
    private suspend fun withBudgets(rows: List<LedgerTransactionEntity>): List<LedgerTransaction> {
        if (rows.isEmpty()) return emptyList()
        return LedgerTransactionMapper.toModels(rows, transactionDao.budgetLinksOf(rows.map { it.meta.id }))
    }
}
