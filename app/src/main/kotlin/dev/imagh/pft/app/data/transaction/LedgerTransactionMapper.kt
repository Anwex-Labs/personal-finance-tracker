package dev.imagh.pft.app.data.transaction

import dev.imagh.pft.app.data.budget.BudgetTransactionEntity
import dev.imagh.pft.app.data.common.EpochMillis
import dev.imagh.pft.app.data.common.MetaMapper
import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.ids.GoalId
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.ledger.transaction.Direction
import dev.imagh.pft.ledger.transaction.LedgerTransaction
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.TxnSource
import dev.imagh.pft.ledger.transaction.TxnState
import dev.imagh.pft.money.Paise
import java.time.Instant

/**
 * Maps a core [LedgerTransaction] to its [LedgerTransactionEntity] row and back. A transaction's budget
 * assignments are not a column: [toRow] leaves `budgetIds` out and [RoomTransactionRepository] writes them as
 * `budget_transaction` rows, and [toModel] takes the ids the caller read. It therefore does not implement the
 * one-argument `EntityMapper`, which could not return a complete transaction.
 *
 * Reading **fails closed**: an unknown `type`, `direction`, `state` or `source`, or an amount that is not
 * positive, is corruption or data from an unsupported future version, and the schema has no `CHECK` to
 * refuse it (Room cannot declare one, slice C plan §4). Guessing a value would show wrong money or hide a
 * transaction from review. The messages name the column only, never the stored value (CLAUDE.md §3.7).
 *
 * The two loan link columns (slice F) fail closed too: both set, or either set on a row that is not an expense, is
 * refused naming the columns (never a loan id). So does the goal link column (slice G): on a transfer leg that is
 * not the incoming one, or beside `neutralised_by_loan_id`, it is refused naming the columns (never a goal id).
 */
object LedgerTransactionMapper {
    /** The row for [model], without its budget assignments. */
    fun toRow(model: LedgerTransaction): LedgerTransactionEntity =
        LedgerTransactionEntity(
            meta = MetaMapper.toColumns(model.meta),
            type = model.type.name,
            direction = model.direction.name,
            amount = model.amount.value,
            occurredAt = EpochMillis.of(model.occurredAt),
            accountId = model.accountId.value,
            title = model.title,
            description = model.description,
            state = model.state.name,
            source = model.source.name,
            bankRef = model.bankRef,
            sourceMessageId = model.sourceMessageId,
            accountFragment = model.accountFragment,
            transferGroupId = model.transferGroupId,
            loanId = model.loanId?.value,
            neutralisedByLoanId = model.neutralisedByLoanId?.value,
            goalId = model.goalId?.value,
        )

    /**
     * The transaction stored in [row].
     *
     * @param budgetIds the transaction's `budget_transaction` rows, read by the caller (there is deliberately no
     *   default: a read path that forgot them would let an edit drop the assignments).
     * @throws IllegalStateException if the type, direction, state or source is not one this build knows,
     *   the amount is not positive, or a loan or goal link column is inconsistent with the rest of the row.
     */
    fun toModel(
        row: LedgerTransactionEntity,
        budgetIds: Set<BudgetId>,
    ): LedgerTransaction {
        val type = checkNotNull(TransactionType.entries.firstOrNull { it.name == row.type }) { unknown("type") }
        val direction =
            checkNotNull(Direction.entries.firstOrNull { it.name == row.direction }) { unknown("direction") }
        val state = TxnState.entries.firstOrNull { it.name == row.state }
        val source = TxnSource.entries.firstOrNull { it.name == row.source }
        check(row.amount > 0) { "A transaction row has a non-positive value in column amount" }
        requireLoanLinksConsistent(row, type)
        requireGoalLinkConsistent(row, type, direction)
        return LedgerTransaction(
            meta = MetaMapper.toMeta(row.meta, ::TransactionId),
            type = type,
            direction = direction,
            amount = Paise(row.amount),
            occurredAt = Instant.ofEpochMilli(row.occurredAt),
            accountId = AccountId(row.accountId),
            title = row.title,
            description = row.description,
            state = checkNotNull(state) { unknown("state") },
            source = checkNotNull(source) { unknown("source") },
            bankRef = row.bankRef,
            sourceMessageId = row.sourceMessageId,
            accountFragment = row.accountFragment,
            transferGroupId = row.transferGroupId,
            budgetIds = budgetIds,
            loanId = row.loanId?.let(::LoanId),
            neutralisedByLoanId = row.neutralisedByLoanId?.let(::LoanId),
            goalId = row.goalId?.let(::GoalId),
        )
    }

    /**
     * [rows] as transactions, in the same order, each with the budgets named by its entries in [links]. A link
     * whose transaction is not among [rows] is dropped.
     *
     * @throws IllegalStateException as [toModel] does, for the first row it refuses.
     */
    fun toModels(
        rows: List<LedgerTransactionEntity>,
        links: List<BudgetTransactionEntity>,
    ): List<LedgerTransaction> {
        val budgetsOf = links.groupBy({ it.transactionId }, { BudgetId(it.budgetId) })
        return rows.map { toModel(it, budgetsOf[it.meta.id].orEmpty().toSet()) }
    }

    /**
     * The loan links (slice F, FD4): at most one is set, and only on an expense. Each is its own check, naming the
     * columns and never a loan id, so a mutation of any one rule fails on its own; they run before
     * [LedgerTransaction] is built, whose `init` would refuse the same rows without naming a column.
     */
    private fun requireLoanLinksConsistent(
        row: LedgerTransactionEntity,
        type: TransactionType,
    ) {
        check(row.loanId == null || row.neutralisedByLoanId == null) {
            "A transaction row has both column loan_id and column neutralised_by_loan_id set"
        }
        check(row.loanId == null || type == TransactionType.EXPENSE) {
            "A transaction row has a value in column loan_id but its column type is not an expense"
        }
        check(row.neutralisedByLoanId == null || type == TransactionType.EXPENSE) {
            "A transaction row has a value in column neutralised_by_loan_id but its column type is not an expense"
        }
    }

    /**
     * The goal link (slice G, GD4 and GD5): on a transfer only the incoming leg holds it, and a converted
     * purchase holds none. As [requireLoanLinksConsistent], each rule is its own check that names the columns and
     * never an id, ahead of [LedgerTransaction]'s `init`.
     */
    private fun requireGoalLinkConsistent(
        row: LedgerTransactionEntity,
        type: TransactionType,
        direction: Direction,
    ) {
        check(row.goalId == null || type != TransactionType.TRANSFER || direction == Direction.IN) {
            "A transaction row has a value in column goal_id on a transfer whose column direction is not incoming"
        }
        check(row.goalId == null || row.neutralisedByLoanId == null) {
            "A transaction row has both column goal_id and column neutralised_by_loan_id set"
        }
    }

    private fun unknown(column: String) = "A transaction row has an unknown value in column $column"
}
