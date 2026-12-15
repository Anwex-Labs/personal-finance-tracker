package dev.imagh.pft.ledger.loan

import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.ledger.validation.LedgerLimits
import dev.imagh.pft.money.Paise
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

/** What a draft is allowed to hold, rule by rule (plan FD2). Pure: no service, no store. */
class LoanDraftTest :
    FunSpec({
        val tooLong = "x".repeat(LedgerLimits.MAX_NAME_LENGTH + 1)
        val longest = "x".repeat(LedgerLimits.MAX_NAME_LENGTH)

        context("lender and name") {
            test("both are trimmed, and a blank name or fragment becomes none") {
                val valid =
                    aDraft(
                        lender = "  HDFC Bank ",
                        name = "  Home loan ",
                        accountFragment = " 4321 ",
                    ).validated()

                valid.lender shouldBe "HDFC Bank"
                valid.name shouldBe "Home loan"
                valid.accountFragment shouldBe "4321"
                val blank = aDraft(name = "   ", accountFragment = "  ").validated()
                blank.name shouldBe null
                blank.accountFragment shouldBe null
                aDraft(name = null, accountFragment = null).validated().name shouldBe null
            }

            test("a blank lender is refused") {
                shouldThrow<LedgerError.BlankName> { aDraft(lender = "   ").validated() }
            }

            test("a lender over the limit is refused, one of exactly the limit is kept") {
                shouldThrow<LedgerError.NameTooLong> { aDraft(lender = tooLong).validated() }
                aDraft(lender = longest).validated().lender shouldBe longest
            }

            test("a name over the limit is refused, one of exactly the limit is kept") {
                shouldThrow<LedgerError.NameTooLong> { aDraft(name = tooLong).validated() }
                aDraft(name = longest).validated().name shouldBe longest
            }
        }

        context("loan account fragment") {
            listOf("123", "12a4", "12345", "१२३४", "12 34").forEach { bad ->
                test("'$bad' is not four ASCII digits") {
                    shouldThrow<LedgerError.InvalidMaskedIdentifier> { aDraft(accountFragment = bad).validated() }
                }
            }
        }

        context("amounts") {
            test("an EMI of zero or less is refused") {
                shouldThrow<LedgerError.AmountNotPositive> { aDraft(emiAmount = Paise.ZERO).validated() }
                shouldThrow<LedgerError.AmountNotPositive> { aDraft(emiAmount = Paise(-1)).validated() }
            }

            test("an EMI over the limit is refused, one of exactly the limit is kept") {
                shouldThrow<LedgerError.AmountTooLarge> {
                    aDraft(emiAmount = Paise(LedgerLimits.MAX_AMOUNT.value + 1)).validated()
                }
                aDraft(emiAmount = LedgerLimits.MAX_AMOUNT).validated().emiAmount shouldBe LedgerLimits.MAX_AMOUNT
            }

            test("a principal of zero or less is refused, and none is allowed") {
                shouldThrow<LedgerError.AmountNotPositive> { aDraft(principal = Paise.ZERO).validated() }
                shouldThrow<LedgerError.AmountNotPositive> { aDraft(principal = Paise(-1)).validated() }
                aDraft(principal = null).validated().principal shouldBe null
            }

            test("a principal over the limit is refused, one of exactly the limit is kept") {
                shouldThrow<LedgerError.AmountTooLarge> {
                    aDraft(principal = Paise(LedgerLimits.MAX_AMOUNT.value + 1)).validated()
                }
                aDraft(principal = LedgerLimits.MAX_AMOUNT).validated().principal shouldBe LedgerLimits.MAX_AMOUNT
            }
        }

        context("interest rate") {
            test("zero is a no-cost EMI and is accepted, as is the highest rate and none") {
                aDraft(interestRateBps = 0).validated().interestRateBps shouldBe 0
                aDraft(interestRateBps = LoanLimits.MAX_RATE_BPS).validated().interestRateBps shouldBe 10_000
                aDraft(interestRateBps = null).validated().interestRateBps shouldBe null
            }

            test("a rate below zero or above the highest is refused") {
                shouldThrow<LedgerError.InvalidRange> { aDraft(interestRateBps = -1).validated() }
                shouldThrow<LedgerError.InvalidRange> {
                    aDraft(interestRateBps = LoanLimits.MAX_RATE_BPS + 1).validated()
                }
            }
        }

        context("tenure and EMIs already paid") {
            test("the shortest and longest tenure and none are accepted") {
                aDraft(tenureMonths = 1).validated().tenureMonths shouldBe 1
                aDraft(tenureMonths = LoanLimits.MAX_TENURE_MONTHS).validated().tenureMonths shouldBe 600
                aDraft(tenureMonths = null).validated().tenureMonths shouldBe null
            }

            test("a tenure of zero or above the longest is refused") {
                shouldThrow<LedgerError.InvalidRange> { aDraft(tenureMonths = 0).validated() }
                shouldThrow<LedgerError.InvalidRange> { aDraft(tenureMonths = -1).validated() }
                shouldThrow<LedgerError.InvalidRange> {
                    aDraft(tenureMonths = LoanLimits.MAX_TENURE_MONTHS + 1).validated()
                }
            }

            test("EMIs already paid below zero are refused") {
                shouldThrow<LedgerError.InvalidRange> { aDraft(emisBeforeTracking = -1).validated() }
            }

            test("EMIs already paid must be fewer than the tenure") {
                aDraft(tenureMonths = 12, emisBeforeTracking = 11).validated().emisBeforeTracking shouldBe 11
                shouldThrow<LedgerError.InvalidRange> { aDraft(tenureMonths = 12, emisBeforeTracking = 12).validated() }
                shouldThrow<LedgerError.InvalidRange> { aDraft(tenureMonths = 12, emisBeforeTracking = 13).validated() }
            }

            test("with no tenure, EMIs already paid are held to the longest tenure") {
                aDraft(tenureMonths = null, emisBeforeTracking = 600).validated().emisBeforeTracking shouldBe 600
                shouldThrow<LedgerError.InvalidRange> {
                    aDraft(tenureMonths = null, emisBeforeTracking = 601).validated()
                }
            }
        }

        context("first EMI date") {
            test("years 1 and 9999 are accepted") {
                aDraft(firstEmiDate = day(1, 1, 1)).validated().firstEmiDate shouldBe day(1, 1, 1)
                aDraft(firstEmiDate = day(9999, 12, 31)).validated().firstEmiDate shouldBe day(9999, 12, 31)
            }

            test("year 10000 and year 0 are refused") {
                shouldThrow<LedgerError.InvalidRange> { aDraft(firstEmiDate = day(10_000, 1, 1)).validated() }
                shouldThrow<LedgerError.InvalidRange> { aDraft(firstEmiDate = day(0, 12, 31)).validated() }
            }
        }

        test("a valid draft comes back unchanged") {
            val draft =
                aDraft(
                    name = "Home loan",
                    tenureMonths = 240,
                    emisBeforeTracking = 36,
                    principal = Paise(500_000_000),
                    interestRateBps = 850,
                )

            draft.validated() shouldBe draft
        }
    })
