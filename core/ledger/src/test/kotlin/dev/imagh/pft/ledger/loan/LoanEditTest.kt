package dev.imagh.pft.ledger.loan

import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.money.Paise
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

private fun anEdit(
    lender: String = "HDFC Bank",
    name: String? = null,
    accountFragment: String? = "1234",
    emiAmount: Paise = Paise(2_500_000),
    tenureMonths: Int? = 240,
    principal: Paise? = null,
    interestRateBps: Int? = null,
) = LoanEdit(lender, name, accountFragment, emiAmount, tenureMonths, principal, interestRateBps)

/** An edit is held to the same rules as a draft, judged against the loan it changes (plan FD2, §12 Q4). */
class LoanEditTest :
    FunSpec({
        test("the edit is trimmed and checked like a draft") {
            val valid = anEdit(lender = " Axis ", name = "  ", accountFragment = " 4321 ").validated(aLoan())

            valid.lender shouldBe "Axis"
            valid.name shouldBe null
            valid.accountFragment shouldBe "4321"
            shouldThrow<LedgerError.BlankName> { anEdit(lender = " ").validated(aLoan()) }
            shouldThrow<LedgerError.InvalidMaskedIdentifier> { anEdit(accountFragment = "12a4").validated(aLoan()) }
            shouldThrow<LedgerError.AmountNotPositive> { anEdit(emiAmount = Paise.ZERO).validated(aLoan()) }
            shouldThrow<LedgerError.InvalidRange> { anEdit(interestRateBps = 10_001).validated(aLoan()) }
            shouldThrow<LedgerError.InvalidRange> { anEdit(tenureMonths = 601).validated(aLoan()) }
        }

        test("a tenure that would not exceed the EMIs already paid is refused") {
            val loan = aLoan(tenureMonths = 240, emisBeforeTracking = 36)

            anEdit(tenureMonths = 37).validated(loan).tenureMonths shouldBe 37
            shouldThrow<LedgerError.InvalidRange> { anEdit(tenureMonths = 36).validated(loan) }
            shouldThrow<LedgerError.InvalidRange> { anEdit(tenureMonths = 12).validated(loan) }
        }

        test("clearing the tenure is fine whatever was paid before tracking") {
            anEdit(tenureMonths = null).validated(aLoan(emisBeforeTracking = 36)).tenureMonths shouldBe null
        }

        test("applying an edit changes the seven editable parts and nothing else") {
            val loan =
                aLoan(
                    firstEmiDate = day(2026, 1, 31),
                    emisBeforeTracking = 36,
                    closedOn = day(2026, 9, 1),
                )

            val edited =
                loan.applying(
                    LoanEdit("Axis", "Car loan", null, Paise(900_000), 60, Paise(4_000_000), 1_050),
                )

            edited shouldBe
                loan.copy(
                    lender = "Axis",
                    name = "Car loan",
                    accountFragment = null,
                    emiAmount = Paise(900_000),
                    tenureMonths = 60,
                    principal = Paise(4_000_000),
                    interestRateBps = 1_050,
                )
        }
    })
