package dev.imagh.pft.recurring

import dev.imagh.pft.ledger.ids.NameBasedId
import dev.imagh.pft.ledger.ids.OccurrenceId
import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.ledger.ids.TransactionId
import java.time.LocalDate

/**
 * The deterministic ids of everything a rule creates for one due date (plan ED6). Two devices that handle
 * the same date derive the same ids, so they can never create two rows for it once sync lands, and devices
 * store them: **pinned by tests, never change the kinds or the parts.** The parts are an internal rule id
 * and an ISO date, never user text. A transfer's leg ids are derived by `TransferService.createRecurring`
 * from [transferGroup].
 */
internal object RecurringIds {
    /** The occurrence of [ruleId] on [dueDate]. */
    fun occurrence(
        ruleId: RecurringRuleId,
        dueDate: LocalDate,
    ) = OccurrenceId(NameBasedId.of("recurring-occurrence", ruleId.value, dueDate.toString()))

    /** The expense or income created for [ruleId] on [dueDate]. */
    fun transaction(
        ruleId: RecurringRuleId,
        dueDate: LocalDate,
    ) = TransactionId(NameBasedId.of("recurring-transaction", ruleId.value, dueDate.toString()))

    /** The transfer group of the transfer created for [ruleId] on [dueDate]. */
    fun transferGroup(
        ruleId: RecurringRuleId,
        dueDate: LocalDate,
    ): String = NameBasedId.of("recurring-transfer", ruleId.value, dueDate.toString())
}
