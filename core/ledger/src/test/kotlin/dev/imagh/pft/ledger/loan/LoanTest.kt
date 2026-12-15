package dev.imagh.pft.ledger.loan

import dev.imagh.pft.ledger.matchers.shouldHaveCompleteAuditFields
import dev.imagh.pft.ledger.validation.LedgerLimits
import dev.imagh.pft.money.Paise
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

/** The loan model: its audit fields, its derived names and the agreement of its stored parts (plan FD2). */
class LoanTest :
    FunSpec({
        context("audit fields") {
            test("a fully populated loan audits every column under its name") {
                val loan =
                    aLoan(
                        lender = "HDFC Bank",
                        name = "Home loan",
                        accountFragment = "1234",
                        emiAmount = Paise(2_500_000),
                        firstEmiDate = day(2026, 1, 5),
                        tenureMonths = 240,
                        emisBeforeTracking = 36,
                        principal = Paise(500_000_000),
                        interestRateBps = 850,
                        closedOn = day(2046, 2, 1),
                    )

                loan.shouldHaveCompleteAuditFields()
                loan.auditFields() shouldBe
                    mapOf(
                        "lender" to "HDFC Bank",
                        "name" to "Home loan",
                        "account_fragment" to "1234",
                        "emi_amount" to "2500000",
                        "first_emi_date" to "2026-01-05",
                        "tenure_months" to "240",
                        "emis_before_tracking" to "36",
                        "principal" to "500000000",
                        "interest_rate_bps" to "850",
                        "closed_on" to "2046-02-01",
                    )
            }

            test("a loan with only the required parts audits the rest as null") {
                val loan =
                    aLoan(
                        name = null,
                        accountFragment = null,
                        tenureMonths = null,
                        principal = null,
                        interestRateBps = null,
                    )

                loan.shouldHaveCompleteAuditFields()
                loan.auditFields() shouldBe
                    mapOf(
                        "lender" to "HDFC Bank",
                        "name" to null,
                        "account_fragment" to null,
                        "emi_amount" to "2500000",
                        "first_emi_date" to "2026-01-05",
                        "tenure_months" to null,
                        "emis_before_tracking" to "0",
                        "principal" to null,
                        "interest_rate_bps" to null,
                        "closed_on" to null,
                    )
            }
        }

        context("display name and state") {
            test("the display name is the name when there is one, else the lender") {
                aLoan(lender = "HDFC Bank", name = "Home loan").displayName shouldBe "Home loan"
                aLoan(lender = "HDFC Bank", name = null).displayName shouldBe "HDFC Bank"
            }

            test("a loan is closed exactly when it has a closed-on date") {
                aLoan(closedOn = null).isClosed shouldBe false
                aLoan(closedOn = day(2026, 6, 1)).isClosed shouldBe true
            }
        }

        context("construction fails closed when the parts disagree") {
            test("EMIs paid before tracking below zero") {
                shouldThrow<IllegalArgumentException> { aLoan(emisBeforeTracking = -1) }
            }

            test("EMIs paid before tracking equal to the tenure, and above it") {
                shouldThrow<IllegalArgumentException> { aLoan(tenureMonths = 12, emisBeforeTracking = 12) }
                shouldThrow<IllegalArgumentException> { aLoan(tenureMonths = 12, emisBeforeTracking = 13) }
                aLoan(tenureMonths = 12, emisBeforeTracking = 11).emisBeforeTracking shouldBe 11
            }

            test("with no tenure, EMIs paid before tracking are held to the longest tenure") {
                aLoan(tenureMonths = null, emisBeforeTracking = LoanLimits.MAX_TENURE_MONTHS)
                shouldThrow<IllegalArgumentException> {
                    aLoan(tenureMonths = null, emisBeforeTracking = LoanLimits.MAX_TENURE_MONTHS + 1)
                }
            }

            test("a tenure of zero, below zero and one past the longest") {
                shouldThrow<IllegalArgumentException> { aLoan(tenureMonths = 0) }
                shouldThrow<IllegalArgumentException> { aLoan(tenureMonths = -5) }
                shouldThrow<IllegalArgumentException> { aLoan(tenureMonths = LoanLimits.MAX_TENURE_MONTHS + 1) }
                aLoan(tenureMonths = 1).tenureMonths shouldBe 1
                aLoan(tenureMonths = LoanLimits.MAX_TENURE_MONTHS).tenureMonths shouldBe LoanLimits.MAX_TENURE_MONTHS
            }

            test("a rate below zero and one past the highest; zero is a no-cost EMI") {
                shouldThrow<IllegalArgumentException> { aLoan(interestRateBps = -1) }
                shouldThrow<IllegalArgumentException> { aLoan(interestRateBps = LoanLimits.MAX_RATE_BPS + 1) }
                aLoan(interestRateBps = 0).interestRateBps shouldBe 0
                aLoan(interestRateBps = LoanLimits.MAX_RATE_BPS).interestRateBps shouldBe LoanLimits.MAX_RATE_BPS
            }

            test("an EMI amount that is zero, negative or above the limit") {
                shouldThrow<IllegalArgumentException> { aLoan(emiAmount = Paise.ZERO) }
                shouldThrow<IllegalArgumentException> { aLoan(emiAmount = Paise(-1)) }
                shouldThrow<IllegalArgumentException> { aLoan(emiAmount = Paise(LedgerLimits.MAX_AMOUNT.value + 1)) }
                aLoan(emiAmount = LedgerLimits.MAX_AMOUNT).emiAmount shouldBe LedgerLimits.MAX_AMOUNT
            }

            test("a principal that is zero, negative or above the limit") {
                shouldThrow<IllegalArgumentException> { aLoan(principal = Paise.ZERO) }
                shouldThrow<IllegalArgumentException> { aLoan(principal = Paise(-1)) }
                shouldThrow<IllegalArgumentException> { aLoan(principal = Paise(LedgerLimits.MAX_AMOUNT.value + 1)) }
                aLoan(principal = LedgerLimits.MAX_AMOUNT).principal shouldBe LedgerLimits.MAX_AMOUNT
            }

            test("the error messages carry no content") {
                val bad =
                    listOf(
                        {
                            aLoan(
                                lender = "Secret Bank",
                                name = "Private",
                                accountFragment = "9876",
                                tenureMonths = 601,
                            )
                        },
                        {
                            aLoan(
                                lender = "Secret Bank",
                                accountFragment = "9876",
                                emiAmount = Paise(7_654_321),
                                interestRateBps = 10_001,
                            )
                        },
                        { aLoan(lender = "Secret Bank", tenureMonths = 77, emisBeforeTracking = 77) },
                        { aLoan(lender = "Secret Bank", emisBeforeTracking = -731) },
                        { aLoan(lender = "Secret Bank", principal = Paise(-7_654_321)) },
                    )
                bad.forEach { build ->
                    val message = shouldThrow<IllegalArgumentException> { build() }.message!!
                    listOf("Secret", "Private", "9876", "7654321", "601", "10001", "10 001", "77", "731").forEach {
                        message.contains(it) shouldBe false
                    }
                }
            }
        }
    })
