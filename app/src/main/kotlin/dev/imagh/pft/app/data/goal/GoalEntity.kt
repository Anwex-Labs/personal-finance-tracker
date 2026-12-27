package dev.imagh.pft.app.data.goal

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import dev.imagh.pft.app.data.common.MetaColumns

/**
 * Table `goal` (schema v11, slice G plan §4): one row per goal, the Room twin of core's `Goal`. Nothing about
 * what has been **saved** is stored (INT-6): a contribution is an ordinary `ledger_transaction` that links to the
 * goal (`ledger_transaction.goal_id`), and the progress is counted when asked.
 *
 * - Money is integer paise: `target_amount` is positive, `saved_before_tracking` zero or more.
 * - `target_date` is ISO `yyyy-MM-dd` text, or null: a calendar day, not an instant.
 * - A goal is archived through the meta column `archived_at`; there is no status column.
 * - `name` is user content: never logged. It is unique among goals that are not deleted, which core checks
 *   (`GoalService`); the table has no unique index.
 * - There is deliberately no `CHECK` constraint: Room cannot declare one on an entity, so these rules live in
 *   core and in [GoalMapper], which fails closed naming the column.
 *
 * The meta columns are embedded, and [Entity.primaryKeys] names `id` because Room does not count a key inside
 * an embedded class. `goal` has no foreign key of its own; `ledger_transaction` declares the one that points here.
 */
@Entity(tableName = "goal", primaryKeys = ["id"])
data class GoalEntity(
    @Embedded val meta: MetaColumns,
    @ColumnInfo(name = "name") val name: String,
    /** What is to be saved, positive paise. */
    @ColumnInfo(name = "target_amount") val targetAmount: Long,
    /** The day to have saved it by, ISO `yyyy-MM-dd`, or null. */
    @ColumnInfo(name = "target_date") val targetDate: String?,
    /** Paise set aside before tracking began, zero or more. */
    @ColumnInfo(name = "saved_before_tracking") val savedBeforeTracking: Long,
)
