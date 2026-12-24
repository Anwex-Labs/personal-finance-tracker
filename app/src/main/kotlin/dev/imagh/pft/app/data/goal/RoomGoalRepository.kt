package dev.imagh.pft.app.data.goal

import dev.imagh.pft.app.data.common.RoomEntityRepository
import dev.imagh.pft.ledger.goal.Goal
import dev.imagh.pft.ledger.goal.GoalRepository
import dev.imagh.pft.ledger.ids.GoalId

/** The Room implementation of core's [GoalRepository]: the shared base plus the one goal query. */
class RoomGoalRepository(
    private val dao: GoalDao,
) : RoomEntityRepository<Goal, GoalEntity, GoalId>(dao, "goal", GoalMapper),
    GoalRepository {
    override suspend fun allLive(): List<Goal> = dao.allLive().map(GoalMapper::toModel)
}
