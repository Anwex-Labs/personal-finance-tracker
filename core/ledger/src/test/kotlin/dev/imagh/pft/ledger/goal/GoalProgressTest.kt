package dev.imagh.pft.ledger.goal

import dev.imagh.pft.ledger.query.tx
import dev.imagh.pft.ledger.transaction.Direction
import dev.imagh.pft.ledger.transaction.LineDraft
import dev.imagh.pft.ledger.transaction.TransactionFixture
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.TxnState
import dev.imagh.pft.ledger.validation.LedgerLimits
import dev.imagh.pft.money.Paise
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.long
import io.kotest.property.checkAll
import java.math.BigInteger
import java.time.LocalDate

private val TODAY = date(2026, 12, 22)

private fun verified(
    amount: Long,
    id: String = "v",
) = tx(id, amount = amount)

private fun unverified(
    amount: Long,
    id: String = "u",
) = tx(id, amount = amount).copy(state = TxnState.UNVERIFIED)

/** A goal of [target] paise with [before] paise saved before tracking, due on [by]. */
private fun goalOf(
    target: Long = 1_00_000_00,
    before: Long = 0,
    by: LocalDate? = null,
) = aGoal(targetAmount = Paise(target), savedBeforeTracking = Paise(before), targetDate = by)

/** `part` of `whole` in basis points, floored and capped, computed without any overflow. */
private fun bps(
    part: Long,
    whole: Long,
): Int =
    BigInteger
        .valueOf(part)
        .multiply(BigInteger.valueOf(10_000))
        .divide(BigInteger.valueOf(whole))
        .min(BigInteger.valueOf(10_000))
        .toInt()

/** What is saved, what is left and the pace to a target date, from a goal and its contributions (plan GD6). Pure. */
class GoalProgressTest :
    FunSpec({
        context("what is saved") {
            test("the amount before tracking and the verified contributions count apart from the unverified") {
                val progress =
                    GoalProgress.of(
                        goalOf(before = 40_000_00),
                        listOf(verified(10_000_00), unverified(5_000_00)),
                        TODAY,
                    )

                progress.savedVerified shouldBe Paise(50_000_00)
                progress.savedUnverified shouldBe Paise(5_000_00)
                progress.saved shouldBe Paise(55_000_00)
                progress.left shouldBe Paise(45_000_00)
                progress.verifiedBps shouldBe 5_000
                progress.unverifiedBps shouldBe 500
                progress.reached shouldBe false
            }

            test("a goal with nothing saved") {
                val progress = GoalProgress.of(goalOf(), emptyList(), TODAY)

                progress.saved shouldBe Paise.ZERO
                progress.left shouldBe Paise(1_00_000_00)
                progress.verifiedBps shouldBe 0
                progress.unverifiedBps shouldBe 0
            }

            test("an income and a transfer leg add to the goal like an expense") {
                val contributions =
                    listOf(
                        tx("e", amount = 100),
                        tx("i", type = TransactionType.INCOME, amount = 200),
                        tx(
                            "t",
                            type = TransactionType.TRANSFER,
                            direction = Direction.IN,
                            amount = 400,
                            group = "g",
                        ),
                    )

                GoalProgress.of(goalOf(), contributions, TODAY).saved shouldBe Paise(700)
            }

            test("an itemised contribution counts its whole amount once") {
                val f = TransactionFixture().start()
                val saved =
                    f.service.create(
                        f.draft(amount = 500).copy(
                            lines =
                                listOf(
                                    LineDraft(amount = Paise(200), categoryId = f.food.meta.id),
                                    LineDraft(amount = Paise(300), categoryId = f.food.meta.id),
                                ),
                        ),
                    )
                saved.lines.size shouldBe 2

                GoalProgress.of(goalOf(), listOf(saved.transaction), TODAY).saved shouldBe Paise(500)
            }
        }

        context("reaching the target") {
            test("exactly the target is reached, one paisa short is not") {
                GoalProgress.of(goalOf(target = 100), listOf(verified(100)), TODAY).reached shouldBe true
                val short = GoalProgress.of(goalOf(target = 100), listOf(verified(99)), TODAY)
                short.reached shouldBe false
                short.left shouldBe Paise(1)
                short.verifiedBps shouldBe 9_900
            }

            test("unverified contributions count towards reaching it") {
                GoalProgress.of(goalOf(target = 100), listOf(unverified(100)), TODAY).reached shouldBe true
            }

            test("more than the target leaves nothing and fills the bar, verified first") {
                val progress =
                    GoalProgress.of(goalOf(target = 100, before = 60), listOf(unverified(90)), TODAY)

                progress.saved shouldBe Paise(150)
                progress.left shouldBe Paise.ZERO
                progress.reached shouldBe true
                progress.verifiedBps shouldBe 6_000
                progress.unverifiedBps shouldBe 4_000
            }

            test("when the verified part alone passes the target the unverified share is nothing") {
                val progress = GoalProgress.of(goalOf(target = 100, before = 150), listOf(unverified(50)), TODAY)

                progress.verifiedBps shouldBe 10_000
                progress.unverifiedBps shouldBe 0
            }

            test("the two shares add up to the share of all that is saved, whatever each rounds to") {
                val progress =
                    GoalProgress.of(goalOf(target = 30_000), listOf(verified(10_001), unverified(20_000)), TODAY)

                progress.reached shouldBe true
                progress.verifiedBps shouldBe 3_333
                progress.unverifiedBps shouldBe 6_667
            }
        }

        context("the pace to the target date") {
            fun paced(
                by: LocalDate?,
                today: LocalDate = TODAY,
                saved: Long = 55_000_00,
            ) = GoalProgress.of(goalOf(before = saved, by = by), emptyList(), today)

            test("31 March seen on 22 December is four months, this one included") {
                val progress = paced(date(2027, 3, 31))

                progress.monthsLeft shouldBe 4
                progress.perMonth shouldBe Paise(11_250_00)
                progress.targetPassed shouldBe false
            }

            test("the pace is rounded up to a whole paisa") {
                val progress =
                    GoalProgress.of(goalOf(target = 10, by = date(2027, 2, 1)), emptyList(), TODAY)

                progress.monthsLeft shouldBe 3
                progress.perMonth shouldBe Paise(4)
            }

            test("a date later this month, or today, is one month") {
                listOf(date(2026, 12, 31), TODAY).forEach {
                    val progress = paced(it)

                    progress.monthsLeft shouldBe 1
                    progress.perMonth shouldBe Paise(45_000_00)
                    progress.targetPassed shouldBe false
                }
            }

            test("the first of next month is two months, however few days away") {
                paced(date(2027, 1, 1), today = date(2026, 12, 31)).monthsLeft shouldBe 2
            }

            test("a date before today has passed, with no pace") {
                val progress = paced(TODAY.minusDays(1))

                progress.targetPassed shouldBe true
                progress.monthsLeft shouldBe null
                progress.perMonth shouldBe null
            }

            test("a reached goal has neither a pace nor a passed date") {
                listOf(TODAY.minusDays(1), date(2027, 3, 31)).forEach {
                    val progress = paced(it, saved = 1_00_000_00)

                    progress.reached shouldBe true
                    progress.targetPassed shouldBe false
                    progress.monthsLeft shouldBe null
                    progress.perMonth shouldBe null
                }
            }

            test("no target date gives neither") {
                val progress = paced(null)

                progress.targetPassed shouldBe false
                progress.monthsLeft shouldBe null
                progress.perMonth shouldBe null
            }
        }

        context("sums that do not fit") {
            val huge = Long.MAX_VALUE

            test("throw instead of wrapping") {
                shouldThrow<ArithmeticException> {
                    GoalProgress.of(goalOf(), listOf(verified(huge, "a"), verified(1, "b")), TODAY)
                }
                shouldThrow<ArithmeticException> {
                    GoalProgress.of(goalOf(before = 1), listOf(verified(huge)), TODAY)
                }
                shouldThrow<ArithmeticException> {
                    GoalProgress.of(goalOf(), listOf(unverified(huge, "a"), unverified(1, "b")), TODAY)
                }
                shouldThrow<ArithmeticException> {
                    GoalProgress.of(goalOf(), listOf(verified(huge), unverified(1)), TODAY)
                }
            }

            test("a share of an amount far above the target is capped before it is multiplied") {
                val progress = GoalProgress.of(goalOf(target = 1), listOf(verified(huge)), TODAY)

                progress.verifiedBps shouldBe 10_000
                progress.unverifiedBps shouldBe 0
            }
        }

        context("for any amounts") {
            val max = LedgerLimits.MAX_AMOUNT.value

            test("the shares are those of exact arithmetic and never pass the whole") {
                checkAll(Arb.long(1L..max), Arb.long(0L..max), Arb.long(1L..max), Arb.long(1L..max)) {
                    target,
                    before,
                    checked,
                    unchecked,
                    ->
                    val progress =
                        GoalProgress.of(
                            goalOf(target = target, before = before),
                            listOf(verified(checked), unverified(unchecked)),
                            TODAY,
                        )

                    progress.verifiedBps shouldBe bps(before + checked, target)
                    progress.verifiedBps + progress.unverifiedBps shouldBe bps(before + checked + unchecked, target)
                    (progress.unverifiedBps >= 0) shouldBe true
                }
            }

            test("the pace is the least whole amount a month that covers what is left") {
                checkAll(Arb.long(1L..max), Arb.long(0L..max), Arb.int(0..4_000)) { target, before, days ->
                    val progress =
                        GoalProgress.of(
                            goalOf(target = target, before = before, by = TODAY.plusDays(days.toLong())),
                            emptyList(),
                            TODAY,
                        )
                    val perMonth = progress.perMonth ?: return@checkAll
                    val months = progress.monthsLeft!!

                    (perMonth.value * months >= progress.left.value) shouldBe true
                    ((perMonth.value - 1) * months < progress.left.value) shouldBe true
                }
            }
        }
    })
