package dev.imagh.pft.app.data.loan

import androidx.room.Dao
import androidx.room.Query
import dev.imagh.pft.app.data.common.BaseDao

/** Reads for `loan`; inserts and updates come from [BaseDao]. No logic: core decides every rule. */
@Dao
interface LoanDao : BaseDao<LoanEntity> {
    @Query("SELECT * FROM loan WHERE id = :id")
    override suspend fun byId(id: String): LoanEntity?

    /** Every row that is not a tombstone, closed ones included, in no particular order. */
    @Query("SELECT * FROM loan WHERE deleted_at IS NULL")
    suspend fun allLive(): List<LoanEntity>
}
