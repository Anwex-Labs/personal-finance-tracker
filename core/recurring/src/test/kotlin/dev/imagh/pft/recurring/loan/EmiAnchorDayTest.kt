package dev.imagh.pft.recurring.loan

import dev.imagh.pft.ledger.time.AnchoredDates
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.time.LocalDate

class EmiAnchorDayTest :
    FunSpec({
        test("a start clamped to a shorter month keeps the first EMI's day") {
            val first = LocalDate.of(2025, 10, 31)
            val start = AnchoredDates.monthsFrom(first, 4)

            start shouldBe LocalDate.of(2026, 2, 28)
            emiAnchorDay(first, start) shouldBe 31
        }

        test("a start on the first EMI's day has no anchor") {
            val first = LocalDate.of(2025, 10, 31)

            emiAnchorDay(first, AnchoredDates.monthsFrom(first, 2)) shouldBe null
            emiAnchorDay(LocalDate.of(2023, 1, 5), LocalDate.of(2026, 1, 5)) shouldBe null
        }

        test("a start on a later day than the first EMI's is not an anchor (the schedule refuses one)") {
            emiAnchorDay(LocalDate.of(2025, 1, 5), LocalDate.of(2025, 3, 20)) shouldBe null
        }
    })
