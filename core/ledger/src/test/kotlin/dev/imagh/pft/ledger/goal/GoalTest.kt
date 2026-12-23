package dev.imagh.pft.ledger.goal

import dev.imagh.pft.ledger.matchers.shouldHaveCompleteAuditFields
import dev.imagh.pft.ledger.validation.LedgerLimits
import dev.imagh.pft.money.Paise
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

/** The goal entity itself: what it audits and what its constructor refuses (plan GD2). */
class GoalTest :
    FunSpec({
        val max = LedgerLimits.MAX_AMOUNT

        test("auditFields lists every column, amounts in paise and the date as ISO text") {
            val goal =
                aGoal(
                    name = "Emergency fund",
                    targetAmount = Paise(1_00_000_00),
                    targetDate = date(2027, 3, 31),
                    savedBeforeTracking = Paise(40_000_00),
                )

            goal.shouldHaveCompleteAuditFields()
            goal.auditType shouldBe "goal"
            goal.auditFields() shouldBe
                mapOf(
                    "name" to "Emergency fund",
                    "target_amount" to "10000000",
                    "target_date" to "2027-03-31",
                    "saved_before_tracking" to "4000000",
                )
        }

        test("a goal with no target date audits it as null") {
            aGoal(targetDate = null).auditFields()["target_date"] shouldBe null
        }

        test("the amounts at the edges of their ranges are accepted, and saved before may exceed the target") {
            aGoal(targetAmount = Paise(1)).targetAmount shouldBe Paise(1)
            aGoal(targetAmount = max, savedBeforeTracking = max).savedBeforeTracking shouldBe max
            aGoal(targetAmount = Paise(100), savedBeforeTracking = Paise(500)).savedBeforeTracking shouldBe Paise(500)
        }

        context("construction fails closed with a fixed message that names no value") {
            fun refusal(build: () -> Goal): String = shouldThrow<IllegalArgumentException> { build() }.message!!

            test("a zero or negative target") {
                refusal { aGoal(name = "secret", targetAmount = Paise.ZERO) } shouldBe "The target is out of range"
                refusal { aGoal(targetAmount = Paise(-777)) } shouldBe "The target is out of range"
            }

            test("a target above the limit") {
                refusal { aGoal(targetAmount = Paise(max.value + 1)) } shouldBe "The target is out of range"
            }

            test("a negative amount saved before tracking") {
                refusal { aGoal(savedBeforeTracking = Paise(-1)) } shouldBe
                    "The amount saved before tracking is out of range"
            }

            test("an amount saved before tracking above the limit") {
                refusal { aGoal(savedBeforeTracking = Paise(max.value + 1)) } shouldBe
                    "The amount saved before tracking is out of range"
            }
        }
    })
