package dev.imagh.pft.ledger.loan

import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.money.Paise

/**
 * What the user changed on an existing loan, **untrusted until [LoanService.edit] has validated it**. It has no
 * first EMI date and no "EMIs paid before tracking": both are fixed at creation because they decide the dates of
 * the EMI schedule (plan §12 Q4); to change them, delete the loan and create it again.
 *
 * @param lender the new lender, trimmed and checked like a new loan's.
 * @param name the new name, or null or blank for none.
 * @param accountFragment the last four digits of the loan account, or null or blank for none.
 * @param emiAmount the monthly instalment from now on; EMIs already recorded are not changed.
 * @param tenureMonths how many EMIs there are in all, or null if unknown; it must stay above the EMIs paid
 *   before tracking.
 * @param principal the amount borrowed, or null.
 * @param interestRateBps the yearly rate in basis points, or null.
 */
data class LoanEdit(
    val lender: String,
    val name: String?,
    val accountFragment: String?,
    val emiAmount: Paise,
    val tenureMonths: Int?,
    val principal: Paise?,
    val interestRateBps: Int?,
)

/**
 * This edit with the names trimmed and everything checked, judged against [loan] (its first EMI date and its EMIs
 * paid before tracking, which the edit cannot change): the same rules as [LoanDraft.validated]. Pure.
 *
 * @throws LedgerError.InvalidRange also for a tenure that is not above [loan]'s EMIs paid before tracking.
 * @throws LedgerError for the other refusals listed on [LoanDraft.validated].
 */
internal fun LoanEdit.validated(loan: Loan): LoanEdit {
    val checked =
        LoanDraft(
            lender = lender,
            name = name,
            accountFragment = accountFragment,
            emiAmount = emiAmount,
            firstEmiDate = loan.firstEmiDate,
            tenureMonths = tenureMonths,
            emisBeforeTracking = loan.emisBeforeTracking,
            principal = principal,
            interestRateBps = interestRateBps,
        ).validated()
    return copy(lender = checked.lender, name = checked.name, accountFragment = checked.accountFragment)
}

/** This loan with [edit] applied; [edit] must already be validated for it. Nothing outside the edit changes. */
internal fun Loan.applying(edit: LoanEdit): Loan =
    copy(
        lender = edit.lender,
        name = edit.name,
        accountFragment = edit.accountFragment,
        emiAmount = edit.emiAmount,
        tenureMonths = edit.tenureMonths,
        principal = edit.principal,
        interestRateBps = edit.interestRateBps,
    )
