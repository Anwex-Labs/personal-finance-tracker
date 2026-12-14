package dev.imagh.pft.ledger.time

import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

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
     * The date [months] calendar months after [anchor] (before it when negative), on the anchor's day or the
     * last day of that month if the month is shorter. A 29 Feb anchor lands on 28 Feb in a common year and on
     * 29 Feb again in the next leap year.
     */
    fun monthsFrom(
        anchor: LocalDate,
        months: Long,
    ): LocalDate {
        val month = YearMonth.from(anchor).plusMonths(months)
        return month.atDay(minOf(anchor.dayOfMonth, month.lengthOfMonth()))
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
