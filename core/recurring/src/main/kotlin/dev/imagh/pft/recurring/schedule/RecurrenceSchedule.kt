package dev.imagh.pft.recurring.schedule

import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.recurring.RecurringLimits
import java.time.LocalDate

private const val FIRST_YEAR = 1
private const val MAX_ANCHOR_DAY = 31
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
 * @param anchorDay the real day of the month for a MONTHLY or YEARLY schedule whose [start] was clamped to a
 *   short month's last day (28 Feb standing for the 31st, anchor 31), or null for the start's own day, which
 *   is every schedule that was not clamped. One canonical form: when set, the frequency is MONTHLY or
 *   YEARLY, [start] is the last day of its month, and `start.dayOfMonth < anchorDay <= 31`, so an anchor
 *   never repeats the start's day and the start is always due date 0.
 */
data class RecurrenceSchedule(
    val frequency: Frequency,
    val every: Int,
    val start: LocalDate,
    val endDate: LocalDate?,
    val maxCount: Int?,
    val anchorDay: Int? = null,
) {
    /**
     * This schedule, after checking it.
     *
     * @throws LedgerError.InvalidRange if [every] is outside `1..MAX_EVERY`, both [endDate] and [maxCount]
     *   are set, [endDate] is before [start], [maxCount] is outside `1..MAX_COUNT`, or [start] or [endDate]
     *   is outside years 1 to 9999, or [anchorDay] is set but not in the canonical form above. The message is
     *   fixed and names no date or day.
     */
    fun validated(): RecurrenceSchedule {
        if (every !in 1..RecurringLimits.MAX_EVERY || !endIsValid() || !countIsValid()) throw LedgerError.InvalidRange()
        if (!anchorIsValid()) throw LedgerError.InvalidRange()
        return this
    }

    private fun countIsValid(): Boolean = maxCount == null || maxCount in 1..RecurringLimits.MAX_COUNT

    /** At most one of the two ends, the end date not before the start, both dates inside the year range. */
    private fun endIsValid(): Boolean =
        start.year in SCHEDULE_YEARS &&
            (endDate == null || maxCount == null) &&
            (endDate == null || (endDate >= start && endDate.year in SCHEDULE_YEARS))

    /** No anchor, or one on a month-stepped schedule whose start is a month's last day and whose day is later. */
    private fun anchorIsValid(): Boolean =
        anchorDay == null ||
            (
                (frequency == Frequency.MONTHLY || frequency == Frequency.YEARLY) &&
                    start.dayOfMonth == start.lengthOfMonth() &&
                    anchorDay > start.dayOfMonth &&
                    anchorDay <= MAX_ANCHOR_DAY
            )
}
