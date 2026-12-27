package dev.imagh.pft.ledger.goal

import dev.imagh.pft.ledger.entity.EntityRepository
import dev.imagh.pft.ledger.ids.GoalId

/**
 * Stores [Goal]s. Implemented with Room in `app`, and by `InMemoryGoalRepository` in this module's test
 * fixtures.
 */
interface GoalRepository : EntityRepository<Goal, GoalId> {
    /** Every goal that is not deleted, archived ones included, **in no particular order**. */
    suspend fun allLive(): List<Goal>
}
