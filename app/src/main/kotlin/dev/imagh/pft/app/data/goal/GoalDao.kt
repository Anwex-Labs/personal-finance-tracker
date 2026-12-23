package dev.imagh.pft.app.data.goal

import androidx.room.Dao
import androidx.room.Query
import dev.imagh.pft.app.data.common.BaseDao

/** Reads for `goal`; inserts and updates come from [BaseDao]. No logic: core decides every rule. */
@Dao
interface GoalDao : BaseDao<GoalEntity> {
    @Query("SELECT * FROM goal WHERE id = :id")
    override suspend fun byId(id: String): GoalEntity?

    /** Every row that is not a tombstone, archived ones included, in no particular order. */
    @Query("SELECT * FROM goal WHERE deleted_at IS NULL")
    suspend fun allLive(): List<GoalEntity>
}
