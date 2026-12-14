package dev.imagh.pft.app.data.recurring

import dev.imagh.pft.app.data.common.RoomEntityRepository
import dev.imagh.pft.ledger.ids.OccurrenceId
import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.recurring.Occurrence
import dev.imagh.pft.recurring.OccurrenceRepository

/**
 * The Room implementation of core's [OccurrenceRepository]: the shared [RoomEntityRepository] (get, getLive,
 * insert, update) over `recurring_occurrence` plus [forRule]. An insert or an update that would give a rule two
 * occurrences for one due date fails with `SQLiteConstraintException`, from the table's unique index (plan ED5,
 * §4). Holds no business logic: which date is due, and what a state change means, are core's.
 */
class RoomOccurrenceRepository(
    private val dao: RecurringOccurrenceDao,
) : RoomEntityRepository<Occurrence, RecurringOccurrenceEntity, OccurrenceId>(
        dao,
        "recurring_occurrence",
        OccurrenceMapper,
    ),
    OccurrenceRepository {
    override suspend fun forRule(ruleId: RecurringRuleId): List<Occurrence> =
        dao.forRule(ruleId.value).map(OccurrenceMapper::toModel)
}
