package dev.imagh.pft.ledger.fakes

import dev.imagh.pft.ledger.goal.Goal
import dev.imagh.pft.ledger.goal.GoalRepository
import dev.imagh.pft.ledger.ids.GoalId

/**
 * The in-memory [GoalRepository]: the generic fake plus the goal list. Every write is checked for a complete
 * `auditFields()` by [InMemoryEntityRepository]. [allLive] returns the rows **newest first**, deliberately not in
 * insertion order: the contract promises no order, so a test that passes only because the fake happens to return
 * insertion order is exposed here.
 */
class InMemoryGoalRepository(
    ledger: InMemoryLedgerStore,
) : InMemoryEntityRepository<Goal, GoalId>(ledger, "goal"),
    GoalRepository {
    override suspend fun allLive(): List<Goal> = rows.all().filterNot { it.meta.isDeleted }.reversed()
}
