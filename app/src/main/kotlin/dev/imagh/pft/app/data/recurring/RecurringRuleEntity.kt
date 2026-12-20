package dev.imagh.pft.app.data.recurring

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import dev.imagh.pft.app.data.account.AccountEntity
import dev.imagh.pft.app.data.category.CategoryEntity
import dev.imagh.pft.app.data.common.MetaColumns
import dev.imagh.pft.app.data.loan.LoanEntity

/**
 * Table `recurring_rule` (schema v8, slice E plan §4): one row per recurring rule or subscription, the Room
 * twin of core's `RecurringRule`. The rule's tags are **not** here: they live in the join table
 * [RecurringRuleTagEntity], written with this row in one Room transaction by [RoomRecurringRuleRepository].
 *
 * - `kind`, `type`, `frequency`, `mode` and `status` are enum names. The dates (`start_date`, `end_date`,
 *   `status_since`) are ISO `yyyy-MM-dd` text, as core holds them: a due date is a calendar day, not an
 *   instant. `amount` is positive paise.
 * - `to_account_id` is set for a transfer only and `category_id` is null for a transfer; `end_date` and
 *   `max_count` are never both set; `status_since` is set exactly when the rule is not ACTIVE;
 *   `archived_at` is unused (always null).
 * - `loan_id` (schema v9, slice F plan §4) is set exactly when `kind` is `EMI`: the loan whose schedule this
 *   rule is. It refers to `loan(id)` with no `onDelete` action and was added by `ALTER TABLE ... ADD COLUMN`.
 * - `anchor_day` (schema v10, anchor day plan AN6) is the loan's real day of the month, 29 to 31, kept when an
 *   EMI rule's `start_date` was clamped to a short month's last day (28 Feb standing for the 31st); null for
 *   every other rule and every row written before v10 (nothing is back-filled, AN7). It was added by
 *   `ALTER TABLE ... ADD COLUMN`, with no index and no `CHECK`: the mapper checks it on read (AN8).
 * - There is deliberately no `CHECK` constraint: Room cannot declare one on an entity, so these rules live
 *   in core and in [RecurringRuleMapper], which fails closed naming the column.
 *
 * The meta columns are embedded, and [Entity.primaryKeys] names `id` because Room does not count a key
 * inside an embedded class. The four foreign keys use Room's default action; each has an index.
 */
@Entity(
    tableName = "recurring_rule",
    primaryKeys = ["id"],
    foreignKeys = [
        ForeignKey(entity = AccountEntity::class, parentColumns = ["id"], childColumns = ["account_id"]),
        ForeignKey(entity = AccountEntity::class, parentColumns = ["id"], childColumns = ["to_account_id"]),
        ForeignKey(entity = CategoryEntity::class, parentColumns = ["id"], childColumns = ["category_id"]),
        ForeignKey(entity = LoanEntity::class, parentColumns = ["id"], childColumns = ["loan_id"]),
    ],
    indices = [
        Index(value = ["account_id"]),
        Index(value = ["to_account_id"]),
        Index(value = ["category_id"]),
        Index(value = ["loan_id"]),
    ],
)
data class RecurringRuleEntity(
    @Embedded val meta: MetaColumns,
    @ColumnInfo(name = "name") val name: String,
    /** The `RuleKind` name. */
    @ColumnInfo(name = "kind") val kind: String,
    /** The `TransactionType` name. */
    @ColumnInfo(name = "type") val type: String,
    /** What each generated transaction is for, positive paise. */
    @ColumnInfo(name = "amount") val amount: Long,
    @ColumnInfo(name = "account_id") val accountId: String,
    /** The destination account of a transfer; null otherwise. */
    @ColumnInfo(name = "to_account_id") val toAccountId: String?,
    @ColumnInfo(name = "category_id") val categoryId: String?,
    /** The `Frequency` name. */
    @ColumnInfo(name = "frequency") val frequency: String,
    /** The step: every this many frequencies, 1 to 99. */
    @ColumnInfo(name = "repeat_every") val repeatEvery: Int,
    /** The first due date, ISO `yyyy-MM-dd`. */
    @ColumnInfo(name = "start_date") val startDate: String,
    /** The last day a due date may fall on, ISO `yyyy-MM-dd`, or null. */
    @ColumnInfo(name = "end_date") val endDate: String?,
    /** How many dates there are in all, or null. */
    @ColumnInfo(name = "max_count") val maxCount: Int?,
    /** The `RuleMode` name. */
    @ColumnInfo(name = "mode") val mode: String,
    /** The `RuleStatus` name. */
    @ColumnInfo(name = "status") val status: String,
    /** The day the rule was paused or cancelled, ISO `yyyy-MM-dd`; null while ACTIVE. */
    @ColumnInfo(name = "status_since") val statusSince: String?,
    /** The loan this rule is the EMI schedule of; set exactly when `kind` is `EMI`. */
    @ColumnInfo(name = "loan_id") val loanId: String?,
    /** The real day of the month a clamped `start_date` stands for (29 to 31); null when not clamped. */
    @ColumnInfo(name = "anchor_day") val anchorDay: Int?,
)
