package dev.imagh.pft.recurring.schedule

import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.recurring.RecurringLimits
import java.time.LocalDate

private const val FIRST_YEAR = 1
internal const val LAST_YEAR = 9999

/** Years a schedule may use: 1 to 9999, as for budgets, so a date always converts to epoch milliseconds. */
internal val SCHEDULE_YEARS = FIRST_YEAR..LAST_YEAR

/**
 * When a recurring rule falls due (plan ED2): every [every] [frequency] steps from [start], until [endDate]
 * or after [maxCount] dates, or for ever. Pure calendar dates: there is no time zone here, so the same
 * schedule gives the same dates on every device.
 *
 * A schedule is plain data and is **not** checked on construction, because a stored row is rebuilt through
 * it; [validated] is the check, and the [OccurrenceEngine] runs it on every call, so an invalid schedule
 * never produces a date.
 *
 * @param every the step, 1 to [RecurringLimits.MAX_EVERY].
 * @param start the first due date (due date 0).
 * @param endDate the last day a date may fall on (inclusive), or null.
 * @param maxCount how many dates there are in all, 1 to [RecurringLimits.MAX_COUNT], or null. At most one of
 *   [endDate] and [maxCount] is set.
 */
data class RecurrenceSchedule(
    val frequency: Frequency,
    val every: Int,
    val start: LocalDate,
    val endDate: LocalDate?,
    val maxCount: Int?,
) {
    /**
     * This schedule, after checking it.
     *
     * @throws LedgerError.InvalidRange if [every] is outside `1..MAX_EVERY`, both [endDate] and [maxCount]
     *   are set, [endDate] is before [start], [maxCount] is outside `1..MAX_COUNT`, or [start] or [endDate]
     *   is outside years 1 to 9999. The message is fixed and names no date.
     */
    fun validated(): RecurrenceSchedule {
        if (every !in 1..RecurringLimits.MAX_EVERY || !endIsValid() || !countIsValid()) throw LedgerError.InvalidRange()
        return this
    }

    private fun countIsValid(): Boolean = maxCount == null || maxCount in 1..RecurringLimits.MAX_COUNT

    /** At most one of the two ends, the end date not before the start, both dates inside the year range. */
    private fun endIsValid(): Boolean =
        start.year in SCHEDULE_YEARS &&
            (endDate == null || maxCount == null) &&
            (endDate == null || (endDate >= start && endDate.year in SCHEDULE_YEARS))
}
