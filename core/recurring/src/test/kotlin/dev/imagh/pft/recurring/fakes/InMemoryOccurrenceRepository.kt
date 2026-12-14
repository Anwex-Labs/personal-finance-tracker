package dev.imagh.pft.recurring.fakes

import dev.imagh.pft.ledger.fakes.InMemoryEntityRepository
import dev.imagh.pft.ledger.fakes.InMemoryLedgerStore
import dev.imagh.pft.ledger.ids.OccurrenceId
import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.recurring.Occurrence
import dev.imagh.pft.recurring.OccurrenceRepository

/**
 * The in-memory [OccurrenceRepository]. It refuses a second occurrence for the same rule and due date, with
 * `IllegalStateException`, on insert and on update, the way the Room table's unique index will (plan §4), so a
 * service test notices code that writes a date twice under different ids. [forRule] returns **newest first**,
 * not in insertion order, for the same reason as the other fakes.
 */
class InMemoryOccurrenceRepository(
    ledger: InMemoryLedgerStore,
) : InMemoryEntityRepository<Occurrence, OccurrenceId>(ledger, "recurring_occurrence"),
    OccurrenceRepository {
    override suspend fun insert(entity: Occurrence) {
        requireDateFree(entity)
        super.insert(entity)
    }

    override suspend fun update(entity: Occurrence) {
        requireDateFree(entity)
        super.update(entity)
    }

    override suspend fun forRule(ruleId: RecurringRuleId): List<Occurrence> =
        rows.all().filter { it.ruleId == ruleId }.reversed()

    /** No other occurrence of the same rule has this due date. */
    private fun requireDateFree(entity: Occurrence) {
        check(
            rows.all().none {
                it.meta.id != entity.meta.id &&
                    it.ruleId == entity.ruleId &&
                    it.dueDate == entity.dueDate
            },
        ) {
            "Duplicate (rule, due date)"
        }
    }
}
