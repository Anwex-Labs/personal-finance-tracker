package dev.imagh.pft.recurring

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe

/** The two date questions the lists ask of a rule, over plain data (plan ED13). */
class RuleDatesTest :
    FunSpec({
        // Monthly on the 1st from 1 Nov 2026.
        val rule = aRule()

        context("next due") {
            test("is the first due date from today on, today included") {
                RuleDates.next(rule, emptySet(), day(2026, 12, 1)) shouldBe day(2026, 12, 1)
                RuleDates.next(rule, emptySet(), day(2026, 12, 2)) shouldBe day(2027, 1, 1)
            }

            test("skips a date that has a row, whatever the row says (confirmed early, waiting, skipped)") {
                val processed = setOf(day(2027, 1, 1))

                RuleDates.next(rule, processed, day(2026, 12, 7)) shouldBe day(2027, 2, 1)
            }

            test("skips a run of dates that all have rows") {
                val processed = setOf(day(2027, 1, 1), day(2027, 2, 1), day(2027, 3, 1))

                RuleDates.next(rule, processed, day(2026, 12, 7)) shouldBe day(2027, 4, 1)
            }

            test("ignores rows before today") {
                RuleDates.next(rule, setOf(day(2026, 11, 1), day(2026, 12, 1)), day(2026, 12, 7)) shouldBe
                    day(2027, 1, 1)
            }

            test("is null for a paused or cancelled rule") {
                val paused = aRule(status = RuleStatus.PAUSED, statusSince = day(2026, 12, 2))
                val cancelled = aRule(status = RuleStatus.CANCELLED, statusSince = day(2026, 12, 2))

                RuleDates.next(paused, emptySet(), day(2026, 12, 7)) shouldBe null
                RuleDates.next(cancelled, emptySet(), day(2026, 12, 7)) shouldBe null
            }

            test("is null once the end date has passed, and the last date is still next on its own day") {
                val ending = aRule(endDate = day(2026, 12, 15))

                RuleDates.next(ending, emptySet(), day(2026, 12, 1)) shouldBe day(2026, 12, 1)
                RuleDates.next(ending, setOf(day(2026, 12, 1)), day(2026, 12, 2)) shouldBe null
            }

            test("is null after the last of a limited count, also when that date was handled early") {
                val counted = aRule(maxCount = 3) // 1 Nov, 1 Dec, 1 Jan

                RuleDates.next(counted, emptySet(), day(2026, 12, 7)) shouldBe day(2027, 1, 1)
                RuleDates.next(counted, setOf(day(2027, 1, 1)), day(2026, 12, 7)) shouldBe null
            }
        }

        context("dates between") {
            test("lists the due dates in the window with both ends included") {
                RuleDates.between(rule, emptySet(), day(2026, 12, 1), day(2027, 2, 1)) shouldContainExactly
                    listOf(day(2026, 12, 1), day(2027, 1, 1), day(2027, 2, 1))
                RuleDates.between(rule, emptySet(), day(2026, 12, 2), day(2027, 1, 31)) shouldContainExactly
                    listOf(day(2027, 1, 1))
            }

            test("leaves out dates that have a row") {
                RuleDates.between(rule, setOf(day(2027, 1, 1)), day(2026, 12, 1), day(2027, 2, 1)) shouldContainExactly
                    listOf(day(2026, 12, 1), day(2027, 2, 1))
            }

            test("is empty for a paused or cancelled rule, and for a window that ends before it starts") {
                val paused = aRule(status = RuleStatus.PAUSED, statusSince = day(2026, 12, 2))

                RuleDates.between(paused, emptySet(), day(2026, 12, 1), day(2027, 2, 1)).shouldBeEmpty()
                RuleDates.between(rule, emptySet(), day(2027, 2, 1), day(2026, 12, 1)).shouldBeEmpty()
            }
        }
    })
