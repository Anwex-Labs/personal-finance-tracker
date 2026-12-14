package dev.imagh.pft.recurring

import dev.imagh.pft.ledger.entity.EntityMeta
import dev.imagh.pft.ledger.entity.LedgerEntity
import dev.imagh.pft.ledger.ids.OccurrenceId
import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.ledger.ids.TransactionId
import java.time.LocalDate

/**
 * What became of one due date of a rule (plan ED5): waiting, created or skipped. There is at most one per
 * rule and date, and its id is derived from both so two devices that handle the same date agree. Occurrences
 * are never deleted.
 *
 * Construction fails closed with `IllegalArgumentException` (a fixed message) unless the state and the
 * transaction agree: CREATED has a [transactionId], PENDING and SKIPPED have none.
 *
 * @param ruleId the rule the date belongs to.
 * @param dueDate the date the rule fell due.
 * @param state PENDING, CREATED or SKIPPED.
 * @param transactionId the transaction created for the date; null unless CREATED. It stays set if that
 *   transaction is deleted later, so catch-up never recreates it.
 */
data class Occurrence(
    override val meta: EntityMeta<OccurrenceId>,
    val ruleId: RecurringRuleId,
    val dueDate: LocalDate,
    val state: OccurrenceState,
    val transactionId: TransactionId?,
) : LedgerEntity<OccurrenceId, Occurrence> {
    init {
        require((state == OccurrenceState.CREATED) == (transactionId != null)) {
            "An occurrence has a transaction exactly when it is created"
        }
    }

    override val auditType = "recurring_occurrence"

    override fun auditFields(): Map<String, String?> =
        mapOf(
            "rule_id" to ruleId.value,
            "due_date" to dueDate.toString(),
            "state" to state.name,
            "transaction_id" to transactionId?.value,
        )

    override fun withMeta(meta: EntityMeta<OccurrenceId>) = copy(meta = meta)
}
