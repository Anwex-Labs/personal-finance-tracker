package dev.imagh.pft.recurring

import java.time.LocalDate

/**
 * A rule as the Recurring list shows it (plan ED13).
 *
 * @param rule the rule, whatever its status.
 * @param nextDue the first due date from today on that has no occurrence yet ([RuleDates.next]); null for a
 *   paused or cancelled rule, or one past its end date or count.
 */
data class RuleSummary(
    val rule: RecurringRule,
    val nextDue: LocalDate?,
)
