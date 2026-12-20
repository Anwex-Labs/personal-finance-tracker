package dev.imagh.pft.recurring.schedule

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.RandomSource
import io.kotest.property.arbitrary.bind
import io.kotest.property.arbitrary.choice
import io.kotest.property.arbitrary.constant
import io.kotest.property.arbitrary.element
import io.kotest.property.arbitrary.enum
import io.kotest.property.arbitrary.filter
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.map
import io.kotest.property.arbitrary.take
import io.kotest.property.checkAll
import java.time.LocalDate
import java.time.Year
import java.time.YearMonth

private val YEARS = 1900..2200

/** Starts in years 1900..2200: any day, the 28th to the 31st (clamped to the month), and 29 Feb of leap years. */
private val starts: Arb<LocalDate> =
    Arb.choice(
        Arb.bind(Arb.int(YEARS), Arb.int(1..12), Arb.int(1..28)) { y, m, day -> LocalDate.of(y, m, day) },
        Arb.bind(Arb.int(YEARS), Arb.int(1..12), Arb.int(28..31)) { y, m, day ->
            YearMonth.of(y, m).atDay(minOf(day, YearMonth.of(y, m).lengthOfMonth()))
        },
        Arb.element(YEARS.filter { Year.isLeap(it.toLong()) }).map { LocalDate.of(it, 2, 29) },
    )

/** Small steps are the common case and the ones that hit month ends; 99 is the largest. */
private val everys: Arb<Int> = Arb.choice(Arb.int(1..4), Arb.int(1..99), Arb.element(99, 12, 13))

/** How a schedule ends: an end date this many days after the start, a count, or never (never both). */
private data class Ending(
    val endOffsetDays: Long?,
    val count: Int?,
)

private val endings: Arb<Ending> =
    Arb.choice(
        Arb.constant(Ending(null, null)),
        Arb.int(0..2000).map { Ending(it.toLong(), null) },
        Arb.int(1..1200).map { Ending(null, it) },
    )

private val schedules: Arb<RecurrenceSchedule> =
    Arb.bind(Arb.enum<Frequency>(), everys, starts, endings) { frequency, every, start, ending ->
        RecurrenceSchedule(
            frequency = frequency,
            every = every,
            start = start,
            endDate = ending.endOffsetDays?.let { start.plusDays(it) },
            maxCount = ending.count,
        )
    }

private val offsets: Arb<Long> = Arb.choice(Arb.int(-60..400).map { it.toLong() }, Arb.int(0..5000).map { it.toLong() })

/** The same dates with the JDK's own arithmetic, one `plus` from the start for each date. */
private fun RecurrenceSchedule.oracle(through: LocalDate): List<LocalDate> =
    generateSequence(0L) { it + 1 }
        .map { k ->
            when (frequency) {
                Frequency.DAILY -> start.plusDays(k * every)
                Frequency.WEEKLY -> start.plusWeeks(k * every)
                Frequency.MONTHLY -> start.plusMonths(k * every)
                Frequency.YEARLY -> start.plusYears(k * every)
            }
        }.takeWhile { it <= through }
        .takeWhile { endDate == null || it <= endDate }
        .take(maxCount ?: Int.MAX_VALUE)
        .toList()

/** A schedule built by clamping a first date on the 29th to 31st, with the JDK's own arithmetic as its oracle. */
private data class AnchoredCase(
    val first: LocalDate,
    val months: Long,
    val schedule: RecurrenceSchedule,
) {
    /** `first + (months + k * step)` months by the JDK, for each date in order, never from the previous date. */
    fun oracle(through: LocalDate): List<LocalDate> {
        val step = if (schedule.frequency == Frequency.YEARLY) 12L * schedule.every else schedule.every.toLong()
        return generateSequence(0L) { it + 1 }
            .map { k -> first.plusMonths(months + k * step) }
            .takeWhile { it <= through }
            .takeWhile { schedule.endDate == null || it <= schedule.endDate }
            .take(schedule.maxCount ?: Int.MAX_VALUE)
            .toList()
    }
}

/** Years 1900..2200, a day from the 29th to the 31st that its month has, or 29 Feb of a leap year. */
private val longDays: Arb<LocalDate> =
    Arb.choice(
        Arb
            .bind(Arb.int(YEARS), Arb.int(1..12), Arb.int(29..31)) { y, m, day -> Triple(y, m, day) }
            .filter { (y, m, day) -> YearMonth.of(y, m).isValidDay(day) }
            .map { (y, m, day) -> LocalDate.of(y, m, day) },
        Arb.element(YEARS.filter { Year.isLeap(it.toLong()) }).map { LocalDate.of(it, 2, 29) },
    )

private val anchoredCases: Arb<AnchoredCase> =
    Arb.bind(longDays, Arb.int(0..60), Arb.element(Frequency.MONTHLY, Frequency.YEARLY), everys, endings) {
        first,
        n,
        frequency,
        every,
        ending,
        ->
        // A yearly schedule steps whole years, so its start is a whole number of years from the first date.
        val months = if (frequency == Frequency.YEARLY) (n / 12 * 12).toLong() else n.toLong()
        val start = first.plusMonths(months)
        AnchoredCase(
            first = first,
            months = months,
            schedule =
                RecurrenceSchedule(
                    frequency = frequency,
                    every = every,
                    start = start,
                    endDate = ending.endOffsetDays?.let { start.plusDays(it) },
                    maxCount = ending.count,
                    anchorDay = first.dayOfMonth.takeIf { it > start.dayOfMonth },
                ),
        )
    }

/** Days of isDueDate checked one by one around the sampled day. */
private const val ANCHORED_WINDOW_DAYS = 100L

class OccurrenceEnginePropertiesTest :
    FunSpec({
        test("dates are strictly increasing, in range, on the end date or before it, and each is due") {
            checkAll(schedules, offsets, offsets) { schedule, a, b ->
                val from = schedule.start.plusDays(a)
                val through = from.plusDays(maxOf(b, 0L))
                val dates = OccurrenceEngine.dueDates(schedule, from, through)
                dates.zipWithNext().forEach { (x, y) -> (x < y) shouldBe true }
                dates.forEach { date ->
                    (date >= schedule.start && date >= from && date <= through) shouldBe true
                    (schedule.endDate == null || date <= schedule.endDate) shouldBe true
                    OccurrenceEngine.isDueDate(schedule, date) shouldBe true
                }
                (dates.size <= (schedule.maxCount ?: Int.MAX_VALUE)) shouldBe true
            }
        }

        test("the dates are the JDK's start plus k steps, never chained") {
            checkAll(schedules, offsets) { schedule, span ->
                val through = schedule.start.plusDays(maxOf(span, 0L) * 3)
                OccurrenceEngine.dueDates(schedule, schedule.start, through) shouldBe schedule.oracle(through)
            }
        }

        test("a range split at any day loses no date and doubles none") {
            checkAll(schedules, offsets, offsets, offsets) { schedule, x, y, z ->
                val a = schedule.start.plusDays(x)
                val b = a.plusDays(maxOf(y, 0L))
                val c = b.plusDays(maxOf(z, 0L))
                val first = OccurrenceEngine.dueDates(schedule, a, b)
                val second = OccurrenceEngine.dueDates(schedule, b.plusDays(1), c)
                first + second shouldBe OccurrenceEngine.dueDates(schedule, a, c)
            }
        }

        test("a range is the whole run from the start, filtered") {
            checkAll(schedules, offsets, offsets) { schedule, x, y ->
                val from = schedule.start.plusDays(x)
                val through = from.plusDays(maxOf(y, 0L))
                OccurrenceEngine.dueDates(schedule, from, through) shouldBe
                    OccurrenceEngine.dueDates(schedule, schedule.start, through).filter { it >= from }
            }
        }

        test("firstOnOrAfter is the first of the dates from there on") {
            checkAll(schedules, offsets) { schedule, x ->
                val from = schedule.start.plusDays(x)
                // A step is at most 366 days per "every", so this reaches the next date if there is one.
                val horizon = from.plusDays(schedule.every * 366L + 366L)
                val expected = OccurrenceEngine.dueDates(schedule, from, horizon).firstOrNull()
                OccurrenceEngine.firstOnOrAfter(schedule, from) shouldBe expected
            }
        }

        context("an anchored schedule, against the JDK oracle") {
            test("the generator makes anchored schedules, so the properties below are not vacuous") {
                val cases = anchoredCases.take(500, RandomSource.seeded(7L)).toList()
                cases.count { it.schedule.anchorDay != null } shouldBeGreaterThan 100
                cases.count { it.schedule.anchorDay == null } shouldBeGreaterThan 20
            }

            test("the dates are the oracle's, within the range, the end and the count") {
                checkAll(anchoredCases, offsets, offsets) { case, a, b ->
                    val from = case.schedule.start.plusDays(a)
                    val through = from.plusDays(maxOf(b, 0L))
                    OccurrenceEngine.dueDates(case.schedule, from, through) shouldBe
                        case.oracle(through).filter { it >= from }
                }
            }

            test("the dates are strictly increasing") {
                checkAll(anchoredCases, offsets) { case, span ->
                    val through = case.schedule.start.plusDays(maxOf(span, 0L) * 3)
                    OccurrenceEngine
                        .dueDates(case.schedule, case.schedule.start, through)
                        .zipWithNext()
                        .forEach { (x, y) -> (x < y) shouldBe true }
                }
            }

            test("a range split at any day loses no date and doubles none") {
                checkAll(anchoredCases, offsets, offsets, offsets) { case, x, y, z ->
                    val a = case.schedule.start.plusDays(x)
                    val b = a.plusDays(maxOf(y, 0L))
                    val c = b.plusDays(maxOf(z, 0L))
                    val first = OccurrenceEngine.dueDates(case.schedule, a, b)
                    val second = OccurrenceEngine.dueDates(case.schedule, b.plusDays(1), c)
                    first + second shouldBe OccurrenceEngine.dueDates(case.schedule, a, c)
                }
            }

            test("isDueDate is true exactly for the dates in the list") {
                checkAll(anchoredCases, offsets) { case, x ->
                    val from = case.schedule.start.plusDays(x)
                    val through = from.plusDays(ANCHORED_WINDOW_DAYS)
                    val due = case.oracle(through).filter { it >= from }.toSet()
                    generateSequence(from) { it.plusDays(1) }
                        .takeWhile { it <= through }
                        .forEach { day -> OccurrenceEngine.isDueDate(case.schedule, day) shouldBe (day in due) }
                }
            }

            test("firstOnOrAfter is the first oracle date on or after the day") {
                checkAll(anchoredCases, offsets) { case, x ->
                    val from = case.schedule.start.plusDays(x)
                    val horizon = from.plusDays(case.schedule.every * 366L * 12L + 366L)
                    OccurrenceEngine.firstOnOrAfter(case.schedule, from) shouldBe
                        case.oracle(horizon).firstOrNull { it >= from }
                }
            }
        }
    })
