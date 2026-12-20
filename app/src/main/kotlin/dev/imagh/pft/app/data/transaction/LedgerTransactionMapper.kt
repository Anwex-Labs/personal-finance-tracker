package dev.imagh.pft.app.data.transaction

import dev.imagh.pft.app.data.common.EpochMillis
import dev.imagh.pft.app.data.common.MetaMapper
import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.ids.BudgetId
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
 * refused naming the columns (never a loan id).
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
        )

    /**
     * The transaction stored in [row].
     *
     * @param budgetIds the transaction's `budget_transaction` rows, read by the caller (there is deliberately no
     *   default: a read path that forgot them would let an edit drop the assignments).
     * @throws IllegalStateException if the type, direction, state or source is not one this build knows,
     *   or the amount is not positive.
     */
    fun toModel(
        row: LedgerTransactionEntity,
        budgetIds: Set<BudgetId>,
    ): LedgerTransaction {
        val type = checkNotNull(TransactionType.entries.firstOrNull { it.name == row.type }) { unknown("type") }
        val direction = Direction.entries.firstOrNull { it.name == row.direction }
        val state = TxnState.entries.firstOrNull { it.name == row.state }
        val source = TxnSource.entries.firstOrNull { it.name == row.source }
        check(row.amount > 0) { "A transaction row has a non-positive value in column amount" }
        requireLoanLinksConsistent(row, type)
        return LedgerTransaction(
            meta = MetaMapper.toMeta(row.meta, ::TransactionId),
            type = type,
            direction = checkNotNull(direction) { unknown("direction") },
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
        )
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

    private fun unknown(column: String) = "A transaction row has an unknown value in column $column"
}
