package dev.imagh.pft.app.data.transaction

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import dev.imagh.pft.app.data.budget.BudgetTransactionEntity
import dev.imagh.pft.app.data.common.BaseDao

/**
 * Reads for `ledger_transaction` and reads and writes for its join table `budget_transaction`; inserts and updates
 * of transactions come from [BaseDao]. No logic: [RoomTransactionRepository] makes a transaction and its budget
 * rows one unit, and the service decides what a transaction may be. The month, filter and search reads are in
 * [TransactionQueryDao].
 */
@Dao
interface TransactionDao : BaseDao<LedgerTransactionEntity> {
    @Query("SELECT * FROM ledger_transaction WHERE id = :id")
    override suspend fun byId(id: String): LedgerTransactionEntity?

    /** True if a transaction on [accountId] is not tombstoned (the in-use check; indexed by `account_id`). */
    @Query("SELECT EXISTS(SELECT 1 FROM ledger_transaction WHERE account_id = :accountId AND deleted_at IS NULL)")
    suspend fun isAccountUsed(accountId: String): Boolean

    /**
     * Every transaction of one transfer group, tombstones included (the legs; indexed by `transfer_group_id`).
     * Bound parameter only; the order is unspecified.
     */
    @Query("SELECT * FROM ledger_transaction WHERE transfer_group_id = :groupId")
    suspend fun byTransferGroup(groupId: String): List<LedgerTransactionEntity>

    /**
     * The budget rows of the given transactions, in no particular order. One bound list per call, at most the
     * legs of one transfer or one transaction, so the variable-count limit never applies.
     */
    @Query("SELECT * FROM budget_transaction WHERE transaction_id IN (:transactionIds)")
    suspend fun budgetLinksOf(transactionIds: List<String>): List<BudgetTransactionEntity>

    /** Adds budget rows; fails (and so rolls the surrounding transaction back) on an unknown budget or transaction. */
    @Insert
    suspend fun insertBudgetLinks(rows: List<BudgetTransactionEntity>)

    /** Removes every budget row of [transactionId]: assignments are replaced as a set, never tombstoned. */
    @Query("DELETE FROM budget_transaction WHERE transaction_id = :transactionId")
    suspend fun deleteBudgetLinksOf(transactionId: String)

    /**
     * The live transactions tied to loan [loanId], as an EMI (`loan_id`) or as the converted purchase
     * (`neutralised_by_loan_id`); tombstones left out, order unspecified. Bound parameter only; each column has
     * its own index. The budget rows come from [budgetLinksLinkedToLoan].
     */
    @Query(
        "SELECT * FROM ledger_transaction WHERE deleted_at IS NULL AND " +
            "(loan_id = :loanId OR neutralised_by_loan_id = :loanId)",
    )
    suspend fun linkedToLoan(loanId: String): List<LedgerTransactionEntity>

    /**
     * The budget rows of exactly the transactions [linkedToLoan] returns, joined to the same predicate rather than
     * passed back as a list of ids (a loan with no tenure has no bound on its EMIs, so no `IN (:ids)`).
     * The `deleted_at` test is redundant with [linkedToLoan]: a budget row of a row that read left out is dropped
     * by `LedgerTransactionMapper.toModels` anyway, as it matches no returned transaction.
     */
    @Query(
        "SELECT bt.* FROM budget_transaction bt JOIN ledger_transaction t ON t.id = bt.transaction_id " +
            "WHERE t.deleted_at IS NULL AND (t.loan_id = :loanId OR t.neutralised_by_loan_id = :loanId)",
    )
    suspend fun budgetLinksLinkedToLoan(loanId: String): List<BudgetTransactionEntity>

    /**
     * The live transactions that are contributions to goal [goalId] (`goal_id`, indexed; for a transfer, the
     * incoming leg), tombstones left out, order unspecified. Bound parameter only. The budget rows come from
     * [budgetLinksLinkedToGoal].
     */
    @Query("SELECT * FROM ledger_transaction WHERE deleted_at IS NULL AND goal_id = :goalId")
    suspend fun linkedToGoal(goalId: String): List<LedgerTransactionEntity>

    /**
     * The budget rows of exactly the transactions [linkedToGoal] returns, joined to the same predicate rather than
     * passed back as a list of ids (a goal has no bound on its contributions, so no `IN (:ids)`). The `deleted_at`
     * test is redundant here as in [budgetLinksLinkedToLoan].
     */
    @Query(
        "SELECT bt.* FROM budget_transaction bt JOIN ledger_transaction t ON t.id = bt.transaction_id " +
            "WHERE t.deleted_at IS NULL AND t.goal_id = :goalId",
    )
    suspend fun budgetLinksLinkedToGoal(goalId: String): List<BudgetTransactionEntity>
}
