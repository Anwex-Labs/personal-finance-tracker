package dev.imagh.pft.recurring

import dev.imagh.pft.recurring.schedule.OccurrenceEngine
import java.time.LocalDate

/**
 * The dates a rule has still to fall due on, as the lists need them (plan ED13): pure functions over a rule
 * and the dates that already have an occurrence row (any state: waiting, created or skipped). It uses the
 * [OccurrenceEngine], the one place a due date is calculated, and only an ACTIVE rule has any: a paused or
 * cancelled rule falls due on nothing.
 */
internal object RuleDates {
    /**
     * The first due date on or after [today] that is not in [processed], or null for a paused or cancelled rule
     * or when the schedule has ended (past its end date or its count). A date the user confirmed or skipped
     * early is processed, so it is not offered again.
     */
    fun next(
        rule: RecurringRule,
        processed: Set<LocalDate>,
        today: LocalDate,
    ): LocalDate? {
        if (rule.status != RuleStatus.ACTIVE) return null
        var date = OccurrenceEngine.firstOnOrAfter(rule.schedule, today)
        while (date != null && date in processed) {
            date = OccurrenceEngine.firstOnOrAfter(rule.schedule, date.plusDays(1))
        }
        return date
    }

    /**
     * The due dates of [rule] in `[from, through]` (both inclusive) that are not in [processed], ascending;
     * empty for a paused or cancelled rule. The caller bounds the window: the list is as long as it is.
     */
    fun between(
        rule: RecurringRule,
        processed: Set<LocalDate>,
        from: LocalDate,
        through: LocalDate,
    ): List<LocalDate> =
        if (rule.status != RuleStatus.ACTIVE) {
            emptyList()
        } else {
            OccurrenceEngine.dueDates(rule.schedule, from, through).filter { it !in processed }
        }
}
