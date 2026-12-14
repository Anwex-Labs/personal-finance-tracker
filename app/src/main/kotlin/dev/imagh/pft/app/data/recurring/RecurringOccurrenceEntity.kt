package dev.imagh.pft.app.data.recurring

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import dev.imagh.pft.app.data.common.MetaColumns
import dev.imagh.pft.app.data.transaction.LedgerTransactionEntity

/**
 * Table `recurring_occurrence` (schema v8, slice E plan §4, ED5): what became of one due date of a rule,
 * the Room twin of core's `Occurrence`. Its id is deterministic (ED6), and **the pair (`rule_id`,
 * `due_date`) is unique**: a second row for a date is refused by the database itself, which is what keeps
 * two concurrent catch-ups from writing a date twice.
 *
 * - `state` is the `OccurrenceState` name; `due_date` is ISO `yyyy-MM-dd` text.
 * - `transaction_id` is set exactly when the state is CREATED. It points at the generated transaction (its
 *   only link: `ledger_transaction` has no recurring column), is nullable, and **stays set if that
 *   transaction is deleted later**, so the row is never removed and catch-up never recreates a deleted
 *   transaction. `archived_at` is unused (always null).
 * - No `CHECK`: the state-and-transaction rule lives in core and in [OccurrenceMapper].
 */
@Entity(
    tableName = "recurring_occurrence",
    primaryKeys = ["id"],
    foreignKeys = [
        ForeignKey(entity = RecurringRuleEntity::class, parentColumns = ["id"], childColumns = ["rule_id"]),
        ForeignKey(entity = LedgerTransactionEntity::class, parentColumns = ["id"], childColumns = ["transaction_id"]),
    ],
    indices = [
        Index(value = ["rule_id", "due_date"], unique = true),
        Index(value = ["transaction_id"]),
    ],
)
data class RecurringOccurrenceEntity(
    @Embedded val meta: MetaColumns,
    @ColumnInfo(name = "rule_id") val ruleId: String,
    /** The date the rule fell due, ISO `yyyy-MM-dd`. */
    @ColumnInfo(name = "due_date") val dueDate: String,
    /** The `OccurrenceState` name. */
    @ColumnInfo(name = "state") val state: String,
    /** The transaction created for the date; null unless CREATED. */
    @ColumnInfo(name = "transaction_id") val transactionId: String?,
)
