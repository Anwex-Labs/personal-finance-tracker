package dev.imagh.pft.app.data.recurring

import androidx.room.Dao
import androidx.room.Query
import dev.imagh.pft.app.data.common.BaseDao

/**
 * Reads for `recurring_occurrence`; inserts and updates come from [BaseDao]. No logic: the one rule here, a
 * rule and a due date have at most one row, is the table's unique index.
 */
@Dao
interface RecurringOccurrenceDao : BaseDao<RecurringOccurrenceEntity> {
    @Query("SELECT * FROM recurring_occurrence WHERE id = :id")
    override suspend fun byId(id: String): RecurringOccurrenceEntity?

    /**
     * Every occurrence row of [ruleId], in no particular order. Occurrences are never deleted, and a tombstone
     * would still hold its date through the unique index, so none is filtered out.
     */
    @Query("SELECT * FROM recurring_occurrence WHERE rule_id = :ruleId")
    suspend fun forRule(ruleId: String): List<RecurringOccurrenceEntity>
}
