package dev.imagh.pft.ledger.time

import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

private const val MAX_DAY_OF_MONTH = 31

/**
 * Month-anchored date maths shared by the budget periods and the recurring-rule engine (plan E ED3): pure
 * functions over calendar dates, no zone, no I/O.
 *
 * **Never chained.** Every date is computed from the anchor, not from the previous result. Chaining would
 * leave an anchor on the 31st stuck on the 28th after February, and a 29 Feb anchor on 28 Feb for ever.
 * From the anchor, 31 Jan gives 28 Feb, then 31 Mar again.
 */
object AnchoredDates {
    /**
     * The date [months] calendar months after [anchor]'s month (before it when negative), on [day] or the
     * last day of that month if the month is shorter. [day] is the anchor's own day unless given: a 29 Feb
     * anchor lands on 28 Feb in a common year and on 29 Feb again in the next leap year. A day other than
     * the anchor's serves a schedule whose first date was clamped (28 Feb standing for the 31st, with
     * `day = 31`), so the real day comes back after a short month.
     *
     * @param day the day of the month to land on, 1 to 31.
     * @throws IllegalArgumentException if [day] is outside 1 to 31 (a programming error: callers check user
     *   and stored data first).
     */
    fun monthsFrom(
        anchor: LocalDate,
        months: Long,
        day: Int = anchor.dayOfMonth,
    ): LocalDate {
        require(day in 1..MAX_DAY_OF_MONTH) { "The day is outside 1 to 31" }
        val month = YearMonth.from(anchor).plusMonths(months)
        return month.atDay(minOf(day, month.lengthOfMonth()))
    }

    /**
     * Whole calendar months from [anchor]'s month to [date]'s month, ignoring the days; negative when [date]
     * is in an earlier month. This counts months, not elapsed time, so 31 Dec to 1 Jan is one.
     */
    fun monthsBetween(
        anchor: LocalDate,
        date: LocalDate,
    ): Long = ChronoUnit.MONTHS.between(YearMonth.from(anchor), YearMonth.from(date))
}
