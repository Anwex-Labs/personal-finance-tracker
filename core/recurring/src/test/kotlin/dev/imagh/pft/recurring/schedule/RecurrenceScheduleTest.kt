package dev.imagh.pft.recurring.schedule

import dev.imagh.pft.ledger.validation.LedgerError
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class RecurrenceScheduleTest :
    FunSpec({
        val start = d(2026, 4, 1)

        test("every frequency is valid with no end") {
            Frequency.entries.forEach { frequency ->
                val schedule = schedule(frequency, start)
                schedule.validated() shouldBe schedule
            }
        }

        test("every 1 and every 99 are valid") {
            schedule(Frequency.DAILY, start, every = 1).validated().every shouldBe 1
            schedule(Frequency.DAILY, start, every = 99).validated().every shouldBe 99
        }

        test("every 0, a negative every and every 100 are refused") {
            listOf(0, -1, 100).forEach { every ->
                shouldThrow<LedgerError.InvalidRange> { schedule(Frequency.MONTHLY, start, every = every).validated() }
            }
        }

        test("an end date on the start is valid, one before it is refused") {
            schedule(Frequency.DAILY, start, endDate = start).validated().endDate shouldBe start
            shouldThrow<LedgerError.InvalidRange> {
                schedule(Frequency.DAILY, start, endDate = start.minusDays(1)).validated()
            }
        }

        test("an end date and a count together are refused") {
            shouldThrow<LedgerError.InvalidRange> {
                schedule(Frequency.MONTHLY, start, endDate = d(2027, 1, 1), maxCount = 3).validated()
            }
        }

        test("a count of 1 and of 1200 are valid, 0 and 1201 are refused") {
            schedule(Frequency.MONTHLY, start, maxCount = 1).validated().maxCount shouldBe 1
            schedule(Frequency.MONTHLY, start, maxCount = 1_200).validated().maxCount shouldBe 1_200
            listOf(0, -1, 1_201).forEach { count ->
                shouldThrow<LedgerError.InvalidRange> {
                    schedule(Frequency.MONTHLY, start, maxCount = count).validated()
                }
            }
        }

        test("a start outside years 1 to 9999 is refused") {
            shouldThrow<LedgerError.InvalidRange> { schedule(Frequency.DAILY, d(0, 12, 31)).validated() }
            shouldThrow<LedgerError.InvalidRange> { schedule(Frequency.DAILY, d(10000, 1, 1)).validated() }
        }

        test("an end date outside years 1 to 9999 is refused") {
            shouldThrow<LedgerError.InvalidRange> {
                schedule(Frequency.DAILY, d(9999, 1, 1), endDate = d(10000, 1, 1)).validated()
            }
        }

        test("the first and last representable days are valid") {
            schedule(Frequency.DAILY, d(1, 1, 1)).validated().start shouldBe d(1, 1, 1)
            schedule(Frequency.DAILY, d(9999, 12, 31), endDate = d(9999, 12, 31)).validated().endDate shouldBe
                d(9999, 12, 31)
        }
    })
