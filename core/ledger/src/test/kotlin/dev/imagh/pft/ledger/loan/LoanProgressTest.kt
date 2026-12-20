package dev.imagh.pft.ledger.loan

import dev.imagh.pft.ledger.query.tx
import dev.imagh.pft.ledger.validation.LedgerLimits
import dev.imagh.pft.money.Paise
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.arbitrary.int
import io.kotest.property.checkAll

/** `n` linked EMIs of [amount] paise, ids `e1`..`en`. */
private fun emis(
    n: Int,
    amount: Long = 2_500_000,
) = (1..n).map { tx("e$it", amount = amount) }

/** What is paid, what is left and when it ends, from the loan and its linked EMIs (plan FD7). Pure. */
class LoanProgressTest :
    FunSpec({
        context("a loan with a tenure") {
            test("36 EMIs before tracking and 2 linked, of 240") {
                val loan =
                    aLoan(
                        emiAmount = Paise(2_500_000),
                        firstEmiDate = day(2026, 1, 5),
                        tenureMonths = 240,
                        emisBeforeTracking = 36,
                    )
                val linked = listOf(tx("e1", amount = 2_450_000), tx("e2", amount = 2_500_000))

                val progress = LoanProgress.of(loan, linked)

                progress.paidCount shouldBe 38
                progress.beforeTracking shouldBe 36
                progress.paidInApp shouldBe Paise(4_950_000)
                progress.leftCount shouldBe 202
                progress.leftToPay shouldBe Paise(202 * 2_500_000L)
                progress.lastEmiDate shouldBe day(2045, 12, 5)
                progress.progressBps shouldBe 1_583
                progress.allPaid shouldBe false
            }

            test("nothing paid yet") {
                val progress = LoanProgress.of(aLoan(tenureMonths = 12, emisBeforeTracking = 0), emptyList())

                progress.paidCount shouldBe 0
                progress.paidInApp shouldBe Paise.ZERO
                progress.leftCount shouldBe 12
                progress.progressBps shouldBe 0
                progress.allPaid shouldBe false
            }

            test("the last EMI falls tenure minus one months after the first, clamped to a short month") {
                val first = day(2026, 1, 31)

                LoanProgress.of(aLoan(firstEmiDate = first, tenureMonths = 1), emptyList()).lastEmiDate shouldBe first
                LoanProgress.of(aLoan(firstEmiDate = first, tenureMonths = 2), emptyList()).lastEmiDate shouldBe
                    day(2026, 2, 28)
                LoanProgress.of(aLoan(firstEmiDate = first, tenureMonths = 14), emptyList()).lastEmiDate shouldBe
                    day(2027, 2, 28)
                LoanProgress.of(aLoan(firstEmiDate = first, tenureMonths = 26), emptyList()).lastEmiDate shouldBe
                    day(2028, 2, 29)
                LoanProgress.of(aLoan(firstEmiDate = first, tenureMonths = 3), emptyList()).lastEmiDate shouldBe
                    day(2026, 3, 31)
            }

            test("the last EMI is counted from the first EMI, not from the ones paid before tracking") {
                val loan = aLoan(firstEmiDate = day(2026, 1, 5), tenureMonths = 24, emisBeforeTracking = 10)

                LoanProgress.of(loan, emptyList()).lastEmiDate shouldBe day(2027, 12, 5)
            }

            test("one EMI short of the tenure is not all paid, exactly the tenure is") {
                val loan = aLoan(tenureMonths = 12, emisBeforeTracking = 0)

                val short = LoanProgress.of(loan, emis(11))
                short.leftCount shouldBe 1
                short.allPaid shouldBe false
                short.progressBps shouldBe 9_166

                val done = LoanProgress.of(loan, emis(12))
                done.leftCount shouldBe 0
                done.leftToPay shouldBe Paise.ZERO
                done.progressBps shouldBe 10_000
                done.allPaid shouldBe true
            }

            test("paid past the tenure leaves nothing, shows full progress and counts every EMI") {
                val loan = aLoan(tenureMonths = 12, emisBeforeTracking = 11)

                val progress = LoanProgress.of(loan, emis(3))

                progress.paidCount shouldBe 14
                progress.leftCount shouldBe 0
                progress.leftToPay shouldBe Paise.ZERO
                progress.progressBps shouldBe 10_000
                progress.allPaid shouldBe true
                progress.paidInApp shouldBe Paise(3 * 2_500_000L)
            }

            test("the largest EMI over the longest tenure is summed exactly") {
                val loan =
                    aLoan(emiAmount = LedgerLimits.MAX_AMOUNT, tenureMonths = LoanLimits.MAX_TENURE_MONTHS)

                val progress = LoanProgress.of(loan, emis(2, amount = LedgerLimits.MAX_AMOUNT.value))

                progress.paidInApp shouldBe Paise(2 * LedgerLimits.MAX_AMOUNT.value)
                progress.leftCount shouldBe 598
                progress.leftToPay shouldBe Paise(598 * LedgerLimits.MAX_AMOUNT.value)
            }

            test("a sum that does not fit in a Long fails instead of wrapping") {
                val loan = aLoan(tenureMonths = 12)

                shouldThrow<ArithmeticException> {
                    LoanProgress.of(loan, listOf(tx("e1", amount = Long.MAX_VALUE), tx("e2", amount = 1)))
                }
            }
        }

        context("a loan with no tenure") {
            test("counts what is paid and knows nothing else") {
                val loan = aLoan(tenureMonths = null, emisBeforeTracking = 4)

                val progress = LoanProgress.of(loan, emis(2))

                progress.paidCount shouldBe 6
                progress.beforeTracking shouldBe 4
                progress.paidInApp shouldBe Paise(5_000_000)
                progress.leftCount shouldBe null
                progress.leftToPay shouldBe null
                progress.lastEmiDate shouldBe null
                progress.progressBps shouldBe null
                progress.allPaid shouldBe false
            }
        }

        test("paid count is the EMIs before tracking plus the linked ones, and left plus paid covers the tenure") {
            checkAll(
                Arb.int(1..LoanLimits.MAX_TENURE_MONTHS),
                Arb.int(0..LoanLimits.MAX_TENURE_MONTHS),
                Arb.int(0..40),
                Arb.int(1..31),
            ) { tenure, beforeSeed, linked, dayOfMonth ->
                val before = beforeSeed % tenure
                val first = day(2026, 1, dayOfMonth)
                val loan = aLoan(firstEmiDate = first, tenureMonths = tenure, emisBeforeTracking = before)

                val progress = LoanProgress.of(loan, emis(linked))

                progress.paidCount shouldBe before + linked
                (progress.leftCount!! >= 0) shouldBe true
                (progress.leftCount!! + progress.paidCount >= tenure) shouldBe true
                (progress.progressBps!! in 0..10_000) shouldBe true
                progress.allPaid shouldBe (progress.paidCount >= tenure)
                // The JDK clamps the day to the month's length, counting from the first date (never chained).
                progress.lastEmiDate shouldBe first.plusMonths(tenure - 1L)
            }
        }
    })
