package dev.imagh.pft.recurring.schedule

import java.time.LocalDate

/** A date by year, month and day, short enough for tables of expected dates. */
internal fun d(
    year: Int,
    month: Int,
    day: Int,
): LocalDate = LocalDate.of(year, month, day)

/** A schedule with the pieces a test cares about; the rest are "forever, every time". */
internal fun schedule(
    frequency: Frequency,
    start: LocalDate,
    every: Int = 1,
    endDate: LocalDate? = null,
    maxCount: Int? = null,
    anchorDay: Int? = null,
): RecurrenceSchedule = RecurrenceSchedule(frequency, every, start, endDate, maxCount, anchorDay)
