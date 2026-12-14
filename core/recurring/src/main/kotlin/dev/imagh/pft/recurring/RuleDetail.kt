package dev.imagh.pft.recurring

import java.time.LocalDate

/**
 * Everything the rule detail screen reads (plan ED13).
 *
 * @param rule the rule, whatever its status.
 * @param nextDue the next date with no occurrence yet ([RuleDates.next]); null for a paused or cancelled rule
 *   or one past its end date or count.
 * @param recent the newest [RecurringLimits.DETAIL_DATES] occurrences, newest due date first.
 * @param problems the references the rule can no longer use (plan ED11); empty when it is fine.
 */
data class RuleDetail(
    val rule: RecurringRule,
    val nextDue: LocalDate?,
    val recent: List<Occurrence>,
    val problems: Set<TemplateProblem>,
)
