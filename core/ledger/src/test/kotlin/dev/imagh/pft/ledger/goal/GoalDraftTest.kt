package dev.imagh.pft.ledger.goal

import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.ledger.validation.LedgerLimits
import dev.imagh.pft.money.Paise
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

/** What a new or edited goal may hold (plan GD2). Pure. */
class GoalDraftTest :
    FunSpec({
        val max = LedgerLimits.MAX_AMOUNT

        context("the name") {
            test("is trimmed") {
                aGoalDraft(name = "  Emergency fund ").validated().name shouldBe "Emergency fund"
            }

            test("may not be blank") {
                shouldThrow<LedgerError.BlankName> { aGoalDraft(name = "   ").validated() }
            }

            test("may be at most the limit long") {
                val longest = "n".repeat(LedgerLimits.MAX_NAME_LENGTH)

                aGoalDraft(name = longest).validated().name shouldBe longest
                shouldThrow<LedgerError.NameTooLong> { aGoalDraft(name = longest + "n").validated() }
            }
        }

        context("the target") {
            test("must be positive") {
                shouldThrow<LedgerError.AmountNotPositive> { aGoalDraft(targetAmount = Paise.ZERO).validated() }
                shouldThrow<LedgerError.AmountNotPositive> { aGoalDraft(targetAmount = Paise(-1)).validated() }
            }

            test("may be the limit and no more") {
                aGoalDraft(targetAmount = max).validated().targetAmount shouldBe max
                shouldThrow<LedgerError.AmountTooLarge> {
                    aGoalDraft(targetAmount = Paise(max.value + 1)).validated()
                }
            }
        }

        context("the target date") {
            test("may be absent, in the past, or at either end of the years") {
                listOf(null, date(2001, 1, 1), date(1, 1, 1), date(9999, 12, 31)).forEach {
                    aGoalDraft(targetDate = it).validated().targetDate shouldBe it
                }
            }

            test("outside years 1 to 9999 is out of range") {
                shouldThrow<LedgerError.InvalidRange> { aGoalDraft(targetDate = date(10_000, 1, 1)).validated() }
                shouldThrow<LedgerError.InvalidRange> { aGoalDraft(targetDate = date(0, 12, 31)).validated() }
            }
        }

        context("the amount saved before tracking") {
            test("may be zero, above the target, or the limit") {
                aGoalDraft(savedBeforeTracking = Paise.ZERO).validated().savedBeforeTracking shouldBe Paise.ZERO
                aGoalDraft(targetAmount = Paise(100), savedBeforeTracking = Paise(500))
                    .validated()
                    .savedBeforeTracking shouldBe Paise(500)
                aGoalDraft(savedBeforeTracking = max).validated().savedBeforeTracking shouldBe max
            }

            test("may not be negative") {
                shouldThrow<LedgerError.InvalidRange> { aGoalDraft(savedBeforeTracking = Paise(-1)).validated() }
                shouldThrow<LedgerError.InvalidRange> {
                    aGoalDraft(savedBeforeTracking = Paise(Long.MIN_VALUE)).validated()
                }
            }

            test("may not exceed the limit") {
                shouldThrow<LedgerError.AmountTooLarge> {
                    aGoalDraft(savedBeforeTracking = Paise(max.value + 1)).validated()
                }
            }
        }

        context("an edit") {
            fun edit(
                name: String = "Holiday",
                targetAmount: Paise = Paise(100),
            ) = GoalEdit(name, targetAmount, null, Paise.ZERO)

            test("is trimmed and checked by the same rules") {
                edit(name = " Holiday ").validated() shouldBe edit()
                shouldThrow<LedgerError.BlankName> { edit(name = " ").validated() }
                shouldThrow<LedgerError.AmountNotPositive> { edit(targetAmount = Paise.ZERO).validated() }
            }
        }
    })
