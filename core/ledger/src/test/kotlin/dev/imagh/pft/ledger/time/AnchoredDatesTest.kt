package dev.imagh.pft.ledger.time

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.arbitrary.bind
import io.kotest.property.arbitrary.choice
import io.kotest.property.arbitrary.element
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.long
import io.kotest.property.arbitrary.map
import io.kotest.property.checkAll
import java.time.LocalDate
import java.time.Year
import java.time.YearMonth

private val YEARS = 1900..2200

/** Anchors in years 1900..2200: any day, the 28th to the 31st (clamped to the month), and 29 Feb of leap years. */
private val anchors: Arb<LocalDate> =
    Arb.choice(
        Arb.bind(Arb.int(YEARS), Arb.int(1..12), Arb.int(1..28)) { y, m, day -> LocalDate.of(y, m, day) },
        Arb.bind(Arb.int(YEARS), Arb.int(1..12), Arb.int(28..31)) { y, m, day ->
            YearMonth.of(y, m).atDay(minOf(day, YearMonth.of(y, m).lengthOfMonth()))
        },
        Arb.element(YEARS.filter { Year.isLeap(it.toLong()) }).map { LocalDate.of(it, 2, 29) },
    )

private val months: Arb<Long> = Arb.long(-4000L..4000L)

private fun d(
    y: Int,
    m: Int,
    day: Int,
) = LocalDate.of(y, m, day)

class AnchoredDatesTest :
    FunSpec({
        context("monthsFrom") {
            test("a short month clamps to its last day") {
                AnchoredDates.monthsFrom(d(2026, 1, 31), 1) shouldBe d(2026, 2, 28)
            }

            test("a leap February keeps the 29th") {
                AnchoredDates.monthsFrom(d(2028, 1, 31), 1) shouldBe d(2028, 2, 29)
            }

            test("the anchor day comes back after a short month, because nothing is chained") {
                AnchoredDates.monthsFrom(d(2026, 1, 31), 2) shouldBe d(2026, 3, 31)
            }

            test("zero months is the anchor itself") {
                AnchoredDates.monthsFrom(d(2026, 1, 31), 0) shouldBe d(2026, 1, 31)
            }

            test("29 Feb steps to 28 Feb in a common year and back to 29 Feb in the next leap year") {
                AnchoredDates.monthsFrom(d(2028, 2, 29), 12) shouldBe d(2029, 2, 28)
                AnchoredDates.monthsFrom(d(2028, 2, 29), 48) shouldBe d(2032, 2, 29)
            }

            test("negative months go back, clamped the same way") {
                AnchoredDates.monthsFrom(d(2026, 3, 31), -1) shouldBe d(2026, 2, 28)
                AnchoredDates.monthsFrom(d(2026, 1, 15), -2) shouldBe d(2025, 11, 15)
                AnchoredDates.monthsFrom(d(2028, 3, 31), -13) shouldBe d(2027, 2, 28)
            }

            test("the result's day is the anchor's day or the month's length, whichever is smaller") {
                checkAll(anchors, months) { anchor, k ->
                    val result = AnchoredDates.monthsFrom(anchor, k)
                    result.dayOfMonth shouldBe minOf(anchor.dayOfMonth, YearMonth.from(result).lengthOfMonth())
                    YearMonth.from(result) shouldBe YearMonth.from(anchor).plusMonths(k)
                }
            }
        }

        context("monthsFrom with a day") {
            test("a clamped anchor reaches its real day in a longer month") {
                AnchoredDates.monthsFrom(d(2026, 2, 28), 1, day = 31) shouldBe d(2026, 3, 31)
            }

            test("the real day is clamped again in a short month, and not chained") {
                AnchoredDates.monthsFrom(d(2026, 2, 28), 2, day = 31) shouldBe d(2026, 4, 30)
            }

            test("29 Feb comes back in the next leap year") {
                AnchoredDates.monthsFrom(d(2027, 2, 28), 12, day = 29) shouldBe d(2028, 2, 29)
            }

            test("negative months go back on the given day, clamped") {
                AnchoredDates.monthsFrom(d(2026, 4, 30), -2, day = 31) shouldBe d(2026, 2, 28)
                AnchoredDates.monthsFrom(d(2026, 4, 30), -1, day = 31) shouldBe d(2026, 3, 31)
            }

            test("the two-argument call is the anchor's own day") {
                checkAll(anchors, months) { anchor, k ->
                    AnchoredDates.monthsFrom(anchor, k) shouldBe AnchoredDates.monthsFrom(anchor, k, anchor.dayOfMonth)
                }
            }

            test("a day outside 1 to 31 is refused, whatever the anchor") {
                listOf(0, 32, -1).forEach { day ->
                    shouldThrow<IllegalArgumentException> { AnchoredDates.monthsFrom(d(2026, 2, 28), 1, day = day) }
                }
            }

            test("the day's bounds 1 and 31 are accepted") {
                AnchoredDates.monthsFrom(d(2026, 2, 28), 1, day = 1) shouldBe d(2026, 3, 1)
                AnchoredDates.monthsFrom(d(2026, 2, 28), 1, day = 31) shouldBe d(2026, 3, 31)
            }
        }

        context("monthsBetween") {
            test("counts calendar months, not days: 31 Dec to 1 Jan is one month") {
                AnchoredDates.monthsBetween(d(2026, 12, 31), d(2027, 1, 1)) shouldBe 1L
            }

            test("crosses a year boundary") {
                AnchoredDates.monthsBetween(d(2026, 11, 15), d(2027, 2, 3)) shouldBe 3L
            }

            test("is negative before the anchor's month") {
                AnchoredDates.monthsBetween(d(2027, 2, 3), d(2026, 11, 15)) shouldBe -3L
            }

            test("is zero within the anchor's month, on either side of the anchor day") {
                AnchoredDates.monthsBetween(d(2026, 5, 15), d(2026, 5, 1)) shouldBe 0L
                AnchoredDates.monthsBetween(d(2026, 5, 15), d(2026, 5, 31)) shouldBe 0L
            }

            test("monthsBetween undoes monthsFrom") {
                checkAll(anchors, months) { anchor, k ->
                    AnchoredDates.monthsBetween(anchor, AnchoredDates.monthsFrom(anchor, k)) shouldBe k
                }
            }
        }
    })
