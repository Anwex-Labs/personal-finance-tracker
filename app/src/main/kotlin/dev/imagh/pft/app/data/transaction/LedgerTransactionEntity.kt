package dev.imagh.pft.app.data.transaction

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import dev.imagh.pft.app.data.account.AccountEntity
import dev.imagh.pft.app.data.common.MetaColumns
import dev.imagh.pft.app.data.goal.GoalEntity
import dev.imagh.pft.app.data.loan.LoanEntity

/**
 * Table `ledger_transaction` (schema v5, slice C plan §4): one row per transaction, the Room twin of
 * core's `LedgerTransaction`. It holds the **payment facts** only. There is no `category_id` and no tag
 * column: classification lives on the transaction's lines (`transaction_line`), so a transaction can be
 * itemised without a second place to keep a category (PRD L-1, L-11).
 *
 * - Money is positive integer paise; the direction says which way it moved. `occurred_at` is epoch
 *   milliseconds UTC like every time column.
 * - `type`, `direction`, `state` and `source` are enum names, validated by [LedgerTransactionMapper] on read.
 * - `account_id` is a foreign key to `account(id)` with no `onDelete` action (rows are tombstoned,
 *   never removed). Its index is the composite `(account_id, occurred_at)`, which also serves the month
 *   list of one account.
 * - There is deliberately no `CHECK (amount > 0)`: Room cannot declare one on an entity, so it would exist
 *   only in migrated databases (plan §2). Core and the mapper hold the rule.
 * - `bank_ref` and `account_fragment` are sensitive: never logged.
 * - `loan_id` and `neutralised_by_loan_id` (schema v9, slice F plan §4) link an expense to a loan: the first when
 *   the expense is one of the loan's EMIs, the second when it is a purchase converted into the loan. Both are
 *   nullable and refer to `loan(id)` with no `onDelete` action. At most one is set, and only on an expense;
 *   [LedgerTransactionMapper] fails closed otherwise (no `CHECK`, as above). They were added by
 *   `ALTER TABLE ... ADD COLUMN` (this table is the full-text content table, so it is never rebuilt).
 * - `goal_id` (schema v11, slice G plan §4) makes a transaction a contribution to a goal. It is nullable, refers
 *   to `goal(id)` with no `onDelete` action, and was added the same way. An expense, an income, an EMI or the
 *   incoming leg of a transfer can hold one; [LedgerTransactionMapper] refuses it on an outgoing leg or on a
 *   converted purchase.
 *
 * The meta columns are embedded, and [Entity.primaryKeys] names `id` because Room does not count a
 * key inside an embedded class.
 */
@Entity(
    tableName = "ledger_transaction",
    primaryKeys = ["id"],
    foreignKeys = [
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["account_id"],
        ),
        ForeignKey(entity = LoanEntity::class, parentColumns = ["id"], childColumns = ["loan_id"]),
        ForeignKey(entity = LoanEntity::class, parentColumns = ["id"], childColumns = ["neutralised_by_loan_id"]),
        ForeignKey(entity = GoalEntity::class, parentColumns = ["id"], childColumns = ["goal_id"]),
    ],
    indices = [
        Index(value = ["occurred_at"]),
        Index(value = ["account_id", "occurred_at"]),
        Index(value = ["transfer_group_id"]),
        Index(value = ["loan_id"]),
        Index(value = ["neutralised_by_loan_id"]),
        Index(value = ["goal_id"]),
    ],
)
data class LedgerTransactionEntity(
    @Embedded val meta: MetaColumns,
    /** The `TransactionType` name. */
    @ColumnInfo(name = "type") val type: String,
    /** The `Direction` name. */
    @ColumnInfo(name = "direction") val direction: String,
    /** Positive paise. */
    @ColumnInfo(name = "amount") val amount: Long,
    /** Epoch milliseconds UTC. */
    @ColumnInfo(name = "occurred_at") val occurredAt: Long,
    @ColumnInfo(name = "account_id") val accountId: String,
    @ColumnInfo(name = "title") val title: String?,
    @ColumnInfo(name = "description") val description: String?,
    /** The `TxnState` name. */
    @ColumnInfo(name = "state") val state: String,
    /** The `TxnSource` name. */
    @ColumnInfo(name = "source") val source: String,
    @ColumnInfo(name = "bank_ref") val bankRef: String?,
    @ColumnInfo(name = "source_message_id") val sourceMessageId: String?,
    @ColumnInfo(name = "account_fragment") val accountFragment: String?,
    @ColumnInfo(name = "transfer_group_id") val transferGroupId: String?,
    /** The loan this expense is an EMI of, or null. */
    @ColumnInfo(name = "loan_id") val loanId: String?,
    /** The loan this purchase was converted into, or null. */
    @ColumnInfo(name = "neutralised_by_loan_id") val neutralisedByLoanId: String?,
    /** The goal this transaction is a contribution to, or null. */
    @ColumnInfo(name = "goal_id") val goalId: String?,
)
