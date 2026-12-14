package dev.imagh.pft.recurring.fakes

import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.recurring.Occurrence
import dev.imagh.pft.recurring.OccurrenceRepository
import java.time.LocalDate

/**
 * An [OccurrenceRepository] that works as [inner] does except that inserting the occurrence of [ruleId] on
 * [dueDate] throws what [error] makes (an unexpected store failure, or a cancellation), after the caller has
 * written everything else in its transaction. It fails **once**: a retry of the same insert in a new
 * transaction works, so a test can tell "gave up on the date" from "tried another way and it worked".
 */
internal class FailingOccurrenceInserts(
    private val inner: OccurrenceRepository,
    private val ruleId: RecurringRuleId,
    private val dueDate: LocalDate,
    private val error: () -> Throwable,
) : OccurrenceRepository by inner {
    private var failed = false

    override suspend fun insert(entity: Occurrence) {
        if (!failed && entity.ruleId == ruleId && entity.dueDate == dueDate) {
            failed = true
            throw error()
        }
        inner.insert(entity)
    }
}

/**
 * An [OccurrenceRepository] whose [forRule] read is stale: it says there are no occurrences, as if another
 * run had written them after this one read. Everything else is [inner]'s.
 */
internal class StaleOccurrenceReads(
    private val inner: OccurrenceRepository,
) : OccurrenceRepository by inner {
    override suspend fun forRule(ruleId: RecurringRuleId): List<Occurrence> = emptyList()
}
