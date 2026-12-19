package dev.imagh.pft.recurring.loan

import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.recurring.day
import dev.imagh.pft.recurring.schedule.Frequency
import dev.imagh.pft.recurring.schedule.OccurrenceEngine
import dev.imagh.pft.recurring.schedule.RecurrenceSchedule
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

/**
 * The monthly recurrence of a loan's EMIs after [paid] of them are paid: the one function behind the rule
 * `EmiRuleWriter.create` writes and the form's preview.
 */
class EmiRecurrenceTest :
    FunSpec({
        test("a 240-month loan from 5 Jan 2023 with 38 paid starts on 5 Mar 2026 with 202 left") {
            emiRecurrence(day(2023, 1, 5), 240, 38) shouldBe
                RecurrenceSchedule(Frequency.MONTHLY, 1, day(2026, 3, 5), null, 202, anchorDay = null)
        }

        test("a first EMI on the 31st whose start is clamped keeps the 31st as its anchor day") {
            val schedule = emiRecurrence(day(2025, 10, 31), 24, 4)

            schedule shouldBe RecurrenceSchedule(Frequency.MONTHLY, 1, day(2026, 2, 28), null, 20, anchorDay = 31)
            OccurrenceEngine.dueDates(schedule, schedule.start, day(2026, 5, 1)) shouldBe
                listOf(day(2026, 2, 28), day(2026, 3, 31), day(2026, 4, 30))
        }

        test("no tenure means no count") {
            emiRecurrence(day(2026, 1, 5), null, 3).maxCount shouldBe null
        }

        test("one EMI left is a count of 1") {
            emiRecurrence(day(2026, 1, 5), 12, 11).maxCount shouldBe 1
        }

        test("nothing left (paid equals or passes the tenure) is an invalid range") {
            shouldThrow<LedgerError.InvalidRange> { emiRecurrence(day(2026, 1, 5), 12, 12) }
            shouldThrow<LedgerError.InvalidRange> { emiRecurrence(day(2026, 1, 5), 12, 15) }
        }

        test("a start outside years 1 to 9999 is an invalid range") {
            shouldThrow<LedgerError.InvalidRange> { emiRecurrence(day(9999, 12, 5), null, 1) }
        }

        test("a negative paid count is a programming error, refused with a fixed message") {
            shouldThrow<IllegalArgumentException> { emiRecurrence(day(2026, 1, 5), 12, -1) }.message shouldBe
                "EMIs paid cannot be negative"
        }
    })
