package dev.imagh.pft.recurring

import dev.imagh.pft.ledger.entity.EntityRepository
import dev.imagh.pft.ledger.ids.OccurrenceId
import dev.imagh.pft.ledger.ids.RecurringRuleId

/**
 * Where occurrences are stored: [EntityRepository]'s read and write plus the one query they need. A rule and a
 * due date have at most one occurrence: the Room implementation (step E3) has a unique index on the pair and a
 * second insert for it fails, as the in-memory fake does. Holds no business logic.
 */
interface OccurrenceRepository : EntityRepository<Occurrence, OccurrenceId> {
    /** Every occurrence of [ruleId], in no particular order: the callers sort. */
    suspend fun forRule(ruleId: RecurringRuleId): List<Occurrence>
}
