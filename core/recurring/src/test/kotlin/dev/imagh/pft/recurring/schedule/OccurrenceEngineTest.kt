package dev.imagh.pft.recurring.schedule

import dev.imagh.pft.ledger.validation.LedgerError
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import java.time.DayOfWeek
import java.time.LocalDate

private val FOREVER: LocalDate = d(2100, 1, 1)

private fun RecurrenceSchedule.all(through: LocalDate = FOREVER): List<LocalDate> =
    OccurrenceEngine.dueDates(this, start, through)

class OccurrenceEngineTest :
    FunSpec({
        context("the sequences") {
            test("daily every 3") {
                schedule(Frequency.DAILY, d(2026, 3, 1), every = 3).all(d(2026, 3, 13)) shouldBe
                    listOf(d(2026, 3, 1), d(2026, 3, 4), d(2026, 3, 7), d(2026, 3, 10), d(2026, 3, 13))
            }

            test("weekly every 2 from a Wednesday stays on Wednesdays") {
                val dates = schedule(Frequency.WEEKLY, d(2026, 12, 2), every = 2).all(d(2027, 1, 13))
                dates shouldBe listOf(d(2026, 12, 2), d(2026, 12, 16), d(2026, 12, 30), d(2027, 1, 13))
                dates.map { it.dayOfWeek }.toSet() shouldBe setOf(DayOfWeek.WEDNESDAY)
            }

            test("monthly from 31 Jan clamps to the month's last day and comes back to the 31st") {
                schedule(Frequency.MONTHLY, d(2026, 1, 31)).all(d(2026, 4, 30)) shouldBe
                    listOf(d(2026, 1, 31), d(2026, 2, 28), d(2026, 3, 31), d(2026, 4, 30))
            }

            test("monthly from 31 Jan in a leap year uses 29 Feb") {
                schedule(Frequency.MONTHLY, d(2028, 1, 31)).all(d(2028, 3, 31)) shouldBe
                    listOf(d(2028, 1, 31), d(2028, 2, 29), d(2028, 3, 31))
            }

            test("monthly every 2 from 31 Jan") {
                schedule(Frequency.MONTHLY, d(2026, 1, 31), every = 2).all(d(2026, 12, 31)) shouldBe
                    listOf(
                        d(2026, 1, 31),
                        d(2026, 3, 31),
                        d(2026, 5, 31),
                        d(2026, 7, 31),
                        d(2026, 9, 30),
                        d(2026, 11, 30),
                    )
            }

            test("yearly from 29 Feb 2028 is 28 Feb in common years and 29 Feb again in 2032") {
                schedule(Frequency.YEARLY, d(2028, 2, 29)).all(d(2032, 12, 31)) shouldBe
                    listOf(d(2028, 2, 29), d(2029, 2, 28), d(2030, 2, 28), d(2031, 2, 28), d(2032, 2, 29))
            }

            test("yearly every 2 steps by 24 months") {
                schedule(Frequency.YEARLY, d(2026, 5, 5), every = 2).all(d(2032, 12, 31)) shouldBe
                    listOf(d(2026, 5, 5), d(2028, 5, 5), d(2030, 5, 5), d(2032, 5, 5))
            }
        }

        context("where a schedule ends") {
            test("the end date is inclusive") {
                val monthly = schedule(Frequency.MONTHLY, d(2026, 1, 1), endDate = d(2026, 3, 1))
                monthly.all() shouldBe listOf(d(2026, 1, 1), d(2026, 2, 1), d(2026, 3, 1))
                schedule(Frequency.MONTHLY, d(2026, 1, 1), endDate = d(2026, 2, 28)).all() shouldBe
                    listOf(d(2026, 1, 1), d(2026, 2, 1))
            }

            test("a count of 3 gives exactly three dates whatever the range") {
                val schedule = schedule(Frequency.MONTHLY, d(2026, 1, 1), maxCount = 3)
                schedule.all(d(2026, 12, 31)) shouldBe listOf(d(2026, 1, 1), d(2026, 2, 1), d(2026, 3, 1))
                schedule.all(FOREVER) shouldHaveSize 3
                OccurrenceEngine.dueDates(schedule, d(1900, 1, 1), d(9999, 12, 31)) shouldHaveSize 3
            }

            test("the count is of the schedule, not of the range asked for") {
                val schedule = schedule(Frequency.MONTHLY, d(2026, 1, 1), maxCount = 3)
                OccurrenceEngine.dueDates(schedule, d(2026, 2, 1), FOREVER) shouldBe
                    listOf(d(2026, 2, 1), d(2026, 3, 1))
                OccurrenceEngine.dueDates(schedule, d(2026, 4, 1), FOREVER).shouldBeEmpty()
            }

            test("a count of 1 is the start only") {
                schedule(Frequency.DAILY, d(2026, 1, 1), maxCount = 1).all() shouldBe listOf(d(2026, 1, 1))
            }
        }

        context("ranges") {
            val monthly = schedule(Frequency.MONTHLY, d(2026, 6, 15))

            test("a range wholly before the start is empty") {
                OccurrenceEngine.dueDates(monthly, d(2026, 1, 1), d(2026, 6, 14)).shouldBeEmpty()
            }

            test("a range that starts before the start begins at the start") {
                OccurrenceEngine.dueDates(monthly, d(2000, 1, 1), d(2026, 7, 15)) shouldBe
                    listOf(d(2026, 6, 15), d(2026, 7, 15))
            }

            test("from after through is empty") {
                OccurrenceEngine.dueDates(monthly, d(2026, 8, 1), d(2026, 7, 31)).shouldBeEmpty()
            }

            test("from and through are both inclusive") {
                OccurrenceEngine.dueDates(monthly, d(2026, 7, 15), d(2026, 9, 15)) shouldBe
                    listOf(d(2026, 7, 15), d(2026, 8, 15), d(2026, 9, 15))
            }

            test("a range with no due date in it is empty") {
                OccurrenceEngine.dueDates(monthly, d(2026, 7, 16), d(2026, 8, 14)).shouldBeEmpty()
            }
        }

        context("near year 9999 the engine stops instead of throwing") {
            test("yearly from 9998 gives 9998 and 9999 only") {
                schedule(Frequency.YEARLY, d(9998, 6, 15)).all(LocalDate.MAX) shouldBe
                    listOf(d(9998, 6, 15), d(9999, 6, 15))
            }

            test("daily on the last two days of 9999") {
                schedule(Frequency.DAILY, d(9999, 12, 30)).all(LocalDate.MAX) shouldBe
                    listOf(d(9999, 12, 30), d(9999, 12, 31))
            }

            test("monthly every 99 from the last day has just the start") {
                schedule(Frequency.MONTHLY, d(9999, 12, 31), every = 99).all(LocalDate.MAX) shouldBe
                    listOf(d(9999, 12, 31))
            }

            test("weekly every 99 and yearly every 99 near the end stop as well") {
                schedule(Frequency.WEEKLY, d(9999, 12, 1), every = 99).all(LocalDate.MAX) shouldBe
                    listOf(d(9999, 12, 1))
                schedule(Frequency.YEARLY, d(9990, 1, 1), every = 99).all(LocalDate.MAX) shouldBe
                    listOf(d(9990, 1, 1))
            }

            test("a range from the largest representable date is empty, whatever the step overflows") {
                Frequency.entries.forEach { frequency ->
                    listOf(1, 7, 98, 99).forEach { every ->
                        val schedule = schedule(frequency, d(2026, 1, 1), every = every)
                        OccurrenceEngine.dueDates(schedule, LocalDate.MAX, LocalDate.MAX).shouldBeEmpty()
                        OccurrenceEngine.firstOnOrAfter(schedule, LocalDate.MAX) shouldBe null
                        OccurrenceEngine.isDueDate(schedule, LocalDate.MAX) shouldBe false
                    }
                }
            }

            test("a range from the smallest representable date begins at the start") {
                val daily = schedule(Frequency.DAILY, d(2026, 1, 1))
                OccurrenceEngine.dueDates(daily, LocalDate.MIN, d(2026, 1, 2)) shouldBe
                    listOf(d(2026, 1, 1), d(2026, 1, 2))
                OccurrenceEngine.firstOnOrAfter(daily, LocalDate.MIN) shouldBe d(2026, 1, 1)
            }

            test("a schedule starting in year 1 reaches a date in year 9999 without overflow") {
                val daily = schedule(Frequency.DAILY, d(1, 1, 1))
                val dates = OccurrenceEngine.dueDates(daily, d(9999, 12, 1), d(9999, 12, 31))
                dates shouldHaveSize 31
                dates.forEach { OccurrenceEngine.isDueDate(daily, it) shouldBe true }
                val yearly = schedule(Frequency.YEARLY, d(1, 1, 1), every = 99)
                OccurrenceEngine.firstOnOrAfter(yearly, d(9901, 1, 1)) shouldBe d(9901, 1, 1)
                OccurrenceEngine.firstOnOrAfter(yearly, d(9901, 1, 2)) shouldBe null
            }
        }

        context("isDueDate and firstOnOrAfter") {
            val monthly = schedule(Frequency.MONTHLY, d(2026, 1, 31))

            test("a due date is due and its neighbours are not") {
                OccurrenceEngine.isDueDate(monthly, d(2026, 2, 28)) shouldBe true
                OccurrenceEngine.isDueDate(monthly, d(2026, 2, 27)) shouldBe false
                OccurrenceEngine.isDueDate(monthly, d(2026, 3, 1)) shouldBe false
                OccurrenceEngine.isDueDate(monthly, d(2026, 3, 31)) shouldBe true
            }

            test("nothing is due before the start or after the end date or the count") {
                OccurrenceEngine.isDueDate(monthly, d(2025, 12, 31)) shouldBe false
                val ended = schedule(Frequency.MONTHLY, d(2026, 1, 31), endDate = d(2026, 3, 30))
                OccurrenceEngine.isDueDate(ended, d(2026, 3, 31)) shouldBe false
                OccurrenceEngine.isDueDate(ended, d(2026, 2, 28)) shouldBe true
                val counted = schedule(Frequency.MONTHLY, d(2026, 1, 31), maxCount = 2)
                OccurrenceEngine.isDueDate(counted, d(2026, 3, 31)) shouldBe false
                OccurrenceEngine.isDueDate(counted, d(2026, 2, 28)) shouldBe true
            }

            test("firstOnOrAfter is the date itself when due, else the next due date") {
                OccurrenceEngine.firstOnOrAfter(monthly, d(2026, 2, 28)) shouldBe d(2026, 2, 28)
                OccurrenceEngine.firstOnOrAfter(monthly, d(2026, 2, 1)) shouldBe d(2026, 2, 28)
                OccurrenceEngine.firstOnOrAfter(monthly, d(2026, 3, 1)) shouldBe d(2026, 3, 31)
            }

            test("firstOnOrAfter a date before the start is the start") {
                OccurrenceEngine.firstOnOrAfter(monthly, d(1990, 1, 1)) shouldBe d(2026, 1, 31)
            }

            test("firstOnOrAfter is null past the end date, the count and year 9999") {
                val ended = schedule(Frequency.WEEKLY, d(2026, 1, 1), endDate = d(2026, 1, 20))
                OccurrenceEngine.firstOnOrAfter(ended, d(2026, 1, 16)) shouldBe null
                OccurrenceEngine.firstOnOrAfter(ended, d(2026, 1, 15)) shouldBe d(2026, 1, 15)
                val counted = schedule(Frequency.DAILY, d(2026, 1, 1), maxCount = 2)
                OccurrenceEngine.firstOnOrAfter(counted, d(2026, 1, 3)) shouldBe null
                val late = schedule(Frequency.YEARLY, d(9999, 5, 5))
                OccurrenceEngine.firstOnOrAfter(late, d(9999, 5, 6)) shouldBe null
            }

            test("each frequency agrees with dueDates over a window") {
                val start = d(2026, 1, 29)
                Frequency.entries.forEach { frequency ->
                    val schedule = schedule(frequency, start, every = 3, endDate = d(2031, 1, 1))
                    val due = OccurrenceEngine.dueDates(schedule, start.minusDays(40), d(2032, 1, 1))
                    generateSequence(start.minusDays(40)) { it.plusDays(1) }
                        .take(2_300)
                        .forEach { day ->
                            OccurrenceEngine.isDueDate(schedule, day) shouldBe (day in due)
                            OccurrenceEngine.firstOnOrAfter(schedule, day) shouldBe due.firstOrNull { it >= day }
                        }
                }
            }
        }

        context("with an anchor day") {
            val clamped = schedule(Frequency.MONTHLY, d(2026, 2, 28), anchorDay = 31)

            test("the dates are the real day, clamped to the month, and never chained") {
                OccurrenceEngine.dueDates(clamped, d(2026, 2, 28), d(2026, 5, 31)) shouldBe
                    listOf(d(2026, 2, 28), d(2026, 3, 31), d(2026, 4, 30), d(2026, 5, 31))
            }

            test("isDueDate is the real day, not the start's day") {
                OccurrenceEngine.isDueDate(clamped, d(2026, 3, 28)) shouldBe false
                OccurrenceEngine.isDueDate(clamped, d(2026, 3, 31)) shouldBe true
            }

            test("firstOnOrAfter finds the real day") {
                OccurrenceEngine.firstOnOrAfter(clamped, d(2026, 3, 1)) shouldBe d(2026, 3, 31)
                OccurrenceEngine.firstOnOrAfter(clamped, d(2026, 3, 31)) shouldBe d(2026, 3, 31)
                OccurrenceEngine.firstOnOrAfter(clamped, d(2026, 4, 1)) shouldBe d(2026, 4, 30)
            }

            test("every 2 months steps from the start in twos") {
                val everyTwo = schedule(Frequency.MONTHLY, d(2026, 2, 28), every = 2, anchorDay = 31)
                everyTwo.all(d(2026, 6, 30)) shouldBe listOf(d(2026, 2, 28), d(2026, 4, 30), d(2026, 6, 30))
            }

            test("a count of 2 stops after the second date") {
                schedule(Frequency.MONTHLY, d(2026, 2, 28), maxCount = 2, anchorDay = 31).all() shouldBe
                    listOf(d(2026, 2, 28), d(2026, 3, 31))
            }

            test("an end date before the real day excludes it") {
                schedule(Frequency.MONTHLY, d(2026, 2, 28), endDate = d(2026, 3, 30), anchorDay = 31).all() shouldBe
                    listOf(d(2026, 2, 28))
            }

            test("29 Feb of a leap year anchored on the 30th gives 30 Mar") {
                OccurrenceEngine.dueDates(
                    schedule(Frequency.MONTHLY, d(2028, 2, 29), anchorDay = 30),
                    d(2028, 2, 29),
                    d(2028, 4, 30),
                ) shouldBe listOf(d(2028, 2, 29), d(2028, 3, 30), d(2028, 4, 30))
            }

            test("yearly anchored on 29 Feb is 29 Feb in leap years and 28 Feb in the others") {
                schedule(Frequency.YEARLY, d(2027, 2, 28), anchorDay = 29).all(d(2032, 12, 31)) shouldBe
                    listOf(
                        d(2027, 2, 28),
                        d(2028, 2, 29),
                        d(2029, 2, 28),
                        d(2030, 2, 28),
                        d(2031, 2, 28),
                        d(2032, 2, 29),
                    )
            }

            test("a range running past year 9999 is short, not an error") {
                val late = schedule(Frequency.MONTHLY, d(9999, 2, 28), anchorDay = 31)
                val dates = OccurrenceEngine.dueDates(late, d(9999, 1, 1), d(10005, 1, 1))
                dates.first() shouldBe d(9999, 2, 28)
                dates.last() shouldBe d(9999, 12, 31)
                dates shouldHaveSize 11
                OccurrenceEngine.firstOnOrAfter(late, d(10000, 1, 1)) shouldBe null
            }

            test("an anchor that is not canonical is refused by every entry point") {
                val equal = schedule(Frequency.MONTHLY, d(2026, 2, 28), anchorDay = 28)
                shouldThrow<LedgerError.InvalidRange> { OccurrenceEngine.dueDates(equal, d(2026, 2, 28), FOREVER) }
                shouldThrow<LedgerError.InvalidRange> { OccurrenceEngine.isDueDate(equal, d(2026, 2, 28)) }
                shouldThrow<LedgerError.InvalidRange> { OccurrenceEngine.firstOnOrAfter(equal, d(2026, 2, 28)) }
            }
        }

        context("an invalid schedule is refused") {
            val invalid = schedule(Frequency.DAILY, d(2026, 1, 1), every = 0)

            test("by every entry point, with InvalidRange") {
                shouldThrow<LedgerError.InvalidRange> { OccurrenceEngine.dueDates(invalid, d(2026, 1, 1), FOREVER) }
                shouldThrow<LedgerError.InvalidRange> { OccurrenceEngine.isDueDate(invalid, d(2026, 1, 1)) }
                shouldThrow<LedgerError.InvalidRange> { OccurrenceEngine.firstOnOrAfter(invalid, d(2026, 1, 1)) }
            }
        }
    })
