package dev.imagh.pft.budget.period

import dev.imagh.pft.ledger.time.AnchoredDates
import dev.imagh.pft.ledger.validation.LedgerError
import java.time.LocalDate
import java.time.temporal.ChronoUnit

private const val DAYS_PER_WEEK = 7L
private const val MONTHS_PER_YEAR = 12L

/**
 * The period maths of a budget (plan BD2): pure functions over calendar dates, no zone, no I/O.
 *
 * **Repeating types.** Every period start is computed from the schedule's anchor, never chained from the
 * previous start. Chaining would leave an anchor on the 31st stuck on the 28th after February, and a
 * 29 Feb yearly anchor on 28 Feb for ever. A period ends the day before the next one starts, so the periods
 * are contiguous and none is empty.
 *
 * - [PeriodType.WEEKLY]: period *k* starts at `anchor + 7k` days.
 * - [PeriodType.MONTHLY]: in the month `anchor + k months`, on the anchor's day or the month's last day if
 *   it is shorter (31 Jan, 28 Feb, 31 Mar, 30 Apr...).
 * - [PeriodType.YEARLY]: the same rule with a 12-month step. A 29 Feb anchor starts on 28 Feb in a common
 *   year and on 29 Feb again in the next leap year.
 *
 * **Single-period types.** [PeriodType.CUSTOM] is one range, [PeriodType.NONE] one open period from the
 * anchor. Neither has a previous or a next period.
 */
object PeriodCalculator {
    /**
     * The period of [schedule] that holds [date], or null before the anchor and after a CUSTOM range. For
     * NONE it is the one open period whenever [date] is on or after the anchor.
     */
    fun containing(
        schedule: BudgetSchedule,
        date: LocalDate,
    ): BudgetPeriod? =
        when (schedule.type) {
            PeriodType.WEEKLY ->
                repeating(schedule, Math.floorDiv(ChronoUnit.DAYS.between(schedule.anchor, date), DAYS_PER_WEEK), date)
            PeriodType.MONTHLY -> repeating(schedule, AnchoredDates.monthsBetween(schedule.anchor, date), date)
            PeriodType.YEARLY -> {
                val months = AnchoredDates.monthsBetween(schedule.anchor, date)
                repeating(schedule, Math.floorDiv(months, MONTHS_PER_YEAR), date)
            }
            PeriodType.CUSTOM, PeriodType.NONE -> first(schedule).takeIf { date in it }
        }

    /** The period that starts on the anchor: the only one for CUSTOM and NONE. */
    fun first(schedule: BudgetSchedule): BudgetPeriod =
        when (schedule.type) {
            PeriodType.WEEKLY, PeriodType.MONTHLY, PeriodType.YEARLY -> byIndex(schedule, 0)
            PeriodType.CUSTOM -> BudgetPeriod(schedule.anchor, checkNotNull(schedule.customEnd))
            PeriodType.NONE -> BudgetPeriod(schedule.anchor, null)
        }

    /** The period before [period], or null at the first period (always null for CUSTOM and NONE). */
    fun previous(
        schedule: BudgetSchedule,
        period: BudgetPeriod,
    ): BudgetPeriod? =
        when (schedule.type) {
            PeriodType.WEEKLY, PeriodType.MONTHLY, PeriodType.YEARLY ->
                containing(schedule, period.start.minusDays(1))
            PeriodType.CUSTOM, PeriodType.NONE -> null
        }

    /**
     * The period after [period], or null for CUSTOM and NONE and once the next period would start after
     * year 9999 (so a period never starts where a date can no longer become epoch milliseconds).
     */
    fun next(
        schedule: BudgetSchedule,
        period: BudgetPeriod,
    ): BudgetPeriod? =
        when (schedule.type) {
            PeriodType.WEEKLY, PeriodType.MONTHLY, PeriodType.YEARLY ->
                containing(schedule, checkNotNull(period.endInclusive).plusDays(1))
                    ?.takeIf { it.start.year in BudgetSchedule.YEAR_RANGE }
            PeriodType.CUSTOM, PeriodType.NONE -> null
        }

    /**
     * The period to show on [today]: the one containing it, or else the first (today is before the anchor,
     * or after a CUSTOM range that has ended).
     */
    fun shown(
        schedule: BudgetSchedule,
        today: LocalDate,
    ): BudgetPeriod = containing(schedule, today) ?: first(schedule)

    /**
     * Up to [n] periods before [period], newest first; fewer when the first period comes sooner, and none
     * for CUSTOM and NONE.
     *
     * @throws LedgerError.InvalidRange if [n] is negative.
     */
    fun previousPeriods(
        schedule: BudgetSchedule,
        period: BudgetPeriod,
        n: Int,
    ): List<BudgetPeriod> {
        if (n < 0) throw LedgerError.InvalidRange()
        return generateSequence(previous(schedule, period)) { previous(schedule, it) }.take(n).toList()
    }
}

/**
 * The period holding [date], given [k], the number of whole steps (weeks, months or years) from the anchor
 * to [date]. [k] is one too high while [date] is before the start of period [k] (an anchor on the 31st,
 * a date on the 30th), so it is checked against that start. Null before the anchor.
 */
private fun repeating(
    schedule: BudgetSchedule,
    k: Long,
    date: LocalDate,
): BudgetPeriod? {
    if (date < schedule.anchor) return null
    val index = if (startOf(schedule, k) <= date) k else k - 1
    return byIndex(schedule, index)
}

/** Period [k] (0 is the first) of a repeating schedule: it ends the day before period `k + 1` starts. */
private fun byIndex(
    schedule: BudgetSchedule,
    k: Long,
): BudgetPeriod = BudgetPeriod(startOf(schedule, k), startOf(schedule, k + 1).minusDays(1))

/** The start of period [k], always computed from the anchor. */
private fun startOf(
    schedule: BudgetSchedule,
    k: Long,
): LocalDate =
    when (schedule.type) {
        PeriodType.WEEKLY -> schedule.anchor.plusDays(DAYS_PER_WEEK * k)
        PeriodType.MONTHLY -> AnchoredDates.monthsFrom(schedule.anchor, k)
        PeriodType.YEARLY -> AnchoredDates.monthsFrom(schedule.anchor, k * MONTHS_PER_YEAR)
        PeriodType.CUSTOM, PeriodType.NONE -> error("A single-period schedule has no repeating starts")
    }
