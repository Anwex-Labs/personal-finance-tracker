package dev.imagh.pft.app.data.recurring

import dev.imagh.pft.app.data.common.EntityMapper
import dev.imagh.pft.app.data.common.MetaMapper
import dev.imagh.pft.ledger.ids.OccurrenceId
import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.recurring.Occurrence
import dev.imagh.pft.recurring.OccurrenceState
import java.time.LocalDate
import java.time.format.DateTimeParseException

/**
 * Maps a core [Occurrence] to its [RecurringOccurrenceEntity] row and back.
 *
 * A stored occurrence is untrusted on read, and the state decides whether catch-up writes a transaction, so an
 * unreadable one **fails closed** with `IllegalStateException` (plan §4, ED5): an unknown `state`, an
 * unparsable `due_date`, a CREATED row without a `transaction_id`, or a PENDING or SKIPPED row with one. The
 * message names the **column**, never the stored value (CLAUDE.md §3.7). The checks run before [Occurrence] is
 * built, whose own `init` would refuse the state disagreement with a different exception and no column named.
 */
object OccurrenceMapper : EntityMapper<Occurrence, RecurringOccurrenceEntity> {
    override fun toRow(model: Occurrence): RecurringOccurrenceEntity =
        RecurringOccurrenceEntity(
            meta = MetaMapper.toColumns(model.meta),
            ruleId = model.ruleId.value,
            dueDate = model.dueDate.toString(),
            state = model.state.name,
            transactionId = model.transactionId?.value,
        )

    /**
     * @throws IllegalStateException if the state is unknown, the date unparsable, or the state and
     *   `transaction_id` disagree (the message names the column, never the value).
     */
    override fun toModel(row: RecurringOccurrenceEntity): Occurrence {
        val state =
            checkNotNull(OccurrenceState.entries.firstOrNull { it.name == row.state }) {
                "A recurring occurrence row has an unknown value in column state"
            }
        val dueDate = parseDate(row.dueDate)
        if (state == OccurrenceState.CREATED) {
            check(row.transactionId != null) { "A recurring occurrence row is missing column transaction_id" }
        } else {
            check(row.transactionId == null) {
                "A recurring occurrence row has an unexpected value in column transaction_id"
            }
        }
        return Occurrence(
            meta = MetaMapper.toMeta(row.meta, ::OccurrenceId),
            ruleId = RecurringRuleId(row.ruleId),
            dueDate = dueDate,
            state = state,
            transactionId = row.transactionId?.let(::TransactionId),
        )
    }

    private fun parseDate(stored: String): LocalDate =
        try {
            LocalDate.parse(stored)
        } catch (_: DateTimeParseException) {
            error("A recurring occurrence row has an unparsable date in column due_date")
        }
}
