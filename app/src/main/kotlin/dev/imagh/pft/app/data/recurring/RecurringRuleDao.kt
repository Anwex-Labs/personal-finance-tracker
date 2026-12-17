package dev.imagh.pft.app.data.recurring

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import dev.imagh.pft.app.data.common.BaseDao

/**
 * Reads and writes for `recurring_rule` and its join table `recurring_rule_tag`; inserts and updates of the
 * rule row come from [BaseDao]. No logic: [RoomRecurringRuleRepository] makes a rule and its tags one unit,
 * and core decides the rules.
 */
@Dao
interface RecurringRuleDao : BaseDao<RecurringRuleEntity> {
    @Query("SELECT * FROM recurring_rule WHERE id = :id")
    override suspend fun byId(id: String): RecurringRuleEntity?

    /** Every rule row that is not a tombstone, any status, in no particular order. */
    @Query("SELECT * FROM recurring_rule WHERE deleted_at IS NULL")
    suspend fun allLive(): List<RecurringRuleEntity>

    /** Every rule row of [loanId], **tombstones included**, in no particular order (slice F, `loan_id` is indexed). */
    @Query("SELECT * FROM recurring_rule WHERE loan_id = :loanId")
    suspend fun ofLoan(loanId: String): List<RecurringRuleEntity>

    /** The tag rows of the given rules, in no particular order. */
    @Query("SELECT * FROM recurring_rule_tag WHERE rule_id IN (:ruleIds)")
    suspend fun tagsOf(ruleIds: List<String>): List<RecurringRuleTagEntity>

    /** Adds tag rows; fails (rolling the surrounding transaction back) on an unknown rule or tag. */
    @Insert
    suspend fun insertTags(rows: List<RecurringRuleTagEntity>)

    /** Removes every tag row of [ruleId]: a rule's tags are replaced as a set, never tombstoned. */
    @Query("DELETE FROM recurring_rule_tag WHERE rule_id = :ruleId")
    suspend fun deleteTagsOf(ruleId: String)
}
