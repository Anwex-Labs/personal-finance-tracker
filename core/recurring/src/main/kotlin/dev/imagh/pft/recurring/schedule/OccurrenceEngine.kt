package dev.imagh.pft.recurring.schedule

import dev.imagh.pft.ledger.time.AnchoredDates
import java.time.LocalDate
import java.time.Month
import java.time.Year
import java.time.temporal.ChronoUnit

private const val DAYS_PER_WEEK = 7L
private const val MONTHS_PER_YEAR = 12L

/** The last day a schedule may use (year 9999). */
private val LAST_DATE: LocalDate = Year.of(LAST_YEAR).atMonth(Month.DECEMBER).atEndOfMonth()

/**
 * The dates a [RecurrenceSchedule] falls due on (plan ED2): pure functions over calendar dates, no zone,
 * no I/O. Every function checks the schedule first ([RecurrenceSchedule.validated]), so an invalid one is
 * `LedgerError.InvalidRange` and never yields a date.
 *
 * **Never chained.** Due date *k* (0 is the start) is computed from the start, not from the previous date.
 * Chaining would leave a rule on the 31st stuck on the 28th after February.
 *
 * - DAILY: `start + k·every` days. WEEKLY: `start + 7·k·every` days.
 * - MONTHLY: [AnchoredDates.monthsFrom] `(start, k·every, day)`: the day, or the month's last day if it is
 *   shorter (31 Jan, 28 Feb, 31 Mar, 30 Apr...). The day is the start's own, or the schedule's
 *   [RecurrenceSchedule.anchorDay] when the start was clamped (start 28 Feb, anchor 31: 28 Feb, 31 Mar,
 *   30 Apr...).
 * - YEARLY: the same with `12·k·every` months, so a 29 Feb start is 28 Feb in a common year and 29 Feb
 *   again in the next leap year; a 28 Feb start anchored on 29 does the same.
 *
 * A date exists only while `k < maxCount` (when set), it is on or before the end date (when set), and its
 * year is 9999 or less. The first date of a range is found by estimate, never by walking from the start,
 * and the engine stops at the range end, so a range near year 9999 is short, not an error. Arithmetic is in
 * `Long`, and no date is built from a range larger than years 1 to 9999.
 */
object OccurrenceEngine {
    /**
     * The due dates in `[from, through]` (both inclusive), ascending. Splitting a range at any day loses no
     * date and repeats none, which is what catch-up relies on. The list is as long as the range, so callers
     * ask for a bounded one.
     */
    fun dueDates(
        schedule: RecurrenceSchedule,
        from: LocalDate,
        through: LocalDate,
    ): List<LocalDate> {
        val checked = schedule.validated()
        val lower = maxOf(from, checked.start)
        if (lower > through || lower > LAST_DATE) return emptyList()
        return generateSequence(firstIndex(checked, lower)) { it + 1 }
            .map { dateAt(checked, it) }
            .takeWhile { it != null && it <= through }
            .filterNotNull()
            .toList()
    }

    /** Whether [date] is one of the schedule's due dates. */
    fun isDueDate(
        schedule: RecurrenceSchedule,
        date: LocalDate,
    ): Boolean = firstOnOrAfter(schedule, date) == date

    /** The first due date on or after [date], or null when there is none (the schedule has ended). */
    fun firstOnOrAfter(
        schedule: RecurrenceSchedule,
        date: LocalDate,
    ): LocalDate? {
        val checked = schedule.validated()
        val lower = maxOf(date, checked.start)
        return if (lower > LAST_DATE) null else dateAt(checked, firstIndex(checked, lower))
    }
}

/** Due date [k], or null once the count, the end date or year 9999 has passed. */
private fun dateAt(
    schedule: RecurrenceSchedule,
    k: Long,
): LocalDate? {
    if (schedule.maxCount != null && k >= schedule.maxCount) return null
    val date = unlimitedDate(schedule, k)
    val ended = (schedule.endDate != null && date > schedule.endDate) || date > LAST_DATE
    return if (ended) null else date
}

/** Due date [k] ignoring where the schedule ends, always computed from the start. */
private fun unlimitedDate(
    schedule: RecurrenceSchedule,
    k: Long,
): LocalDate {
    val day = schedule.anchorDay ?: schedule.start.dayOfMonth
    return when (schedule.frequency) {
        Frequency.DAILY -> schedule.start.plusDays(k * schedule.every)
        Frequency.WEEKLY -> schedule.start.plusDays(DAYS_PER_WEEK * k * schedule.every)
        Frequency.MONTHLY -> AnchoredDates.monthsFrom(schedule.start, k * schedule.every, day)
        Frequency.YEARLY -> AnchoredDates.monthsFrom(schedule.start, MONTHS_PER_YEAR * k * schedule.every, day)
    }
}

/**
 * The index of the first due date on or after [lower] (which is on or after the start and in year 9999 or
 * earlier, so no day or month count overflows), ignoring where the schedule ends.
 */
private fun firstIndex(
    schedule: RecurrenceSchedule,
    lower: LocalDate,
): Long {
    val days = ChronoUnit.DAYS.between(schedule.start, lower)
    return when (schedule.frequency) {
        Frequency.DAILY -> ceilDiv(days, schedule.every.toLong())
        Frequency.WEEKLY -> ceilDiv(days, DAYS_PER_WEEK * schedule.every)
        Frequency.MONTHLY -> monthIndex(schedule, lower, schedule.every.toLong())
        Frequency.YEARLY -> monthIndex(schedule, lower, MONTHS_PER_YEAR * schedule.every)
    }
}

/**
 * First index for a month-stepped schedule. [lower] is [AnchoredDates.monthsBetween] months from the start
 * and each index is [stepMonths] months, so the floor of the ratio is the last index in or before [lower]'s
 * month: its date is on or after [lower] only if it falls late enough in the month, else the next index is
 * (its month is after [lower]'s).
 */
private fun monthIndex(
    schedule: RecurrenceSchedule,
    lower: LocalDate,
    stepMonths: Long,
): Long {
    val k = Math.floorDiv(AnchoredDates.monthsBetween(schedule.start, lower), stepMonths)
    return if (unlimitedDate(schedule, k) >= lower) k else k + 1
}

/** `ceil(a / b)` for `a >= 0` and `b > 0`. */
private fun ceilDiv(
    a: Long,
    b: Long,
): Long = (a + b - 1) / b
