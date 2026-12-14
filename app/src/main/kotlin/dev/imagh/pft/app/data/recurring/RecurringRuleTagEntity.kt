package dev.imagh.pft.app.data.recurring

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import dev.imagh.pft.app.data.tag.TagEntity

/**
 * Table `recurring_rule_tag` (schema v8, slice E plan §4): the tags on the one item each transaction a rule
 * creates has. A **join table, not a ledger entity**, exactly like `BudgetTagEntity`: no meta columns, listed
 * as a non-entity table, its content audited as the rule's `tag_ids`. Rows are replaced as a set, never
 * tombstoned.
 *
 * The primary key `(rule_id, tag_id)` also indexes `rule_id`; the extra index on `tag_id` mirrors
 * `budget_tag`. Both are foreign keys with no `onDelete` action.
 */
@Entity(
    tableName = "recurring_rule_tag",
    primaryKeys = ["rule_id", "tag_id"],
    foreignKeys = [
        ForeignKey(entity = RecurringRuleEntity::class, parentColumns = ["id"], childColumns = ["rule_id"]),
        ForeignKey(entity = TagEntity::class, parentColumns = ["id"], childColumns = ["tag_id"]),
    ],
    indices = [Index(value = ["tag_id"])],
)
data class RecurringRuleTagEntity(
    @ColumnInfo(name = "rule_id") val ruleId: String,
    @ColumnInfo(name = "tag_id") val tagId: String,
)
