package dev.imagh.pft.recurring

import java.time.LocalDate

/**
 * One due date the user may act on (plan ED13): a waiting date under "Needs you", or an upcoming one.
 *
 * @param rule the rule the date belongs to.
 * @param dueDate the date it falls (or fell) due.
 * @param overdue the date is before today. Always false for an upcoming date.
 * @param blocked an automatic rule's date that waits because the ledger could not create it (a record it uses
 *   was deleted or archived: "Couldn't add automatically"). Always false for an upcoming date.
 */
data class DueItem(
    val rule: RecurringRule,
    val dueDate: LocalDate,
    val overdue: Boolean,
    val blocked: Boolean,
)
