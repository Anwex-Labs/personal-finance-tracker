package dev.imagh.pft.recurring.schedule

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.arbitrary.bind
import io.kotest.property.arbitrary.choice
import io.kotest.property.arbitrary.constant
import io.kotest.property.arbitrary.element
import io.kotest.property.arbitrary.enum
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.map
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
    })
