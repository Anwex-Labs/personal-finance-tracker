package dev.imagh.pft.ledger.loan

import dev.imagh.pft.ledger.account.AccountRules
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.ledger.validation.LedgerLimits
import dev.imagh.pft.ledger.validation.Validation
import dev.imagh.pft.money.Paise
import java.time.LocalDate

/**
 * What the user entered for a new loan, **untrusted until [LoanService.create] has validated it**. M1b's
 * discovery will build one from a detected loan SMS, so it is as untrusted as anything typed.
 *
 * @param lender required; trimmed and length-checked.
 * @param name optional; blank means none.
 * @param accountFragment the last four digits of the loan account, or null or blank for none.
 * @param emiAmount the monthly instalment in paise, positive.
 * @param firstEmiDate the date of the loan's first EMI ever (years 1 to 9999).
 * @param tenureMonths how many EMIs there are in all, or null if unknown.
 * @param emisBeforeTracking how many EMIs were paid before tracking began (fixed after creation).
 * @param principal the amount borrowed in paise, or null.
 * @param interestRateBps the yearly rate in basis points, or null; 0 is a no-cost EMI.
 */
data class LoanDraft(
    val lender: String,
    val name: String? = null,
    val accountFragment: String? = null,
    val emiAmount: Paise,
    val firstEmiDate: LocalDate,
    val tenureMonths: Int? = null,
    val emisBeforeTracking: Int = 0,
    val principal: Paise? = null,
    val interestRateBps: Int? = null,
)

/**
 * This draft with the names trimmed (blank optionals as null) and every part checked against its range: what
 * [LoanService] writes. Pure.
 *
 * @throws LedgerError.BlankName / [LedgerError.NameTooLong] for the lender or the name.
 * @throws LedgerError.InvalidMaskedIdentifier for a fragment that is not four ASCII digits.
 * @throws LedgerError.AmountNotPositive / [LedgerError.AmountTooLarge] for the EMI or the principal.
 * @throws LedgerError.InvalidRange for a first EMI date outside years 1 to 9999, a tenure outside
 *   1..[LoanLimits.MAX_TENURE_MONTHS], a rate outside 0..[LoanLimits.MAX_RATE_BPS], or EMIs paid before
 *   tracking below zero or not fewer than the tenure (at most [LoanLimits.MAX_TENURE_MONTHS] with no tenure).
 */
internal fun LoanDraft.validated(): LoanDraft {
    val checkedLender = Validation.requireName(lender, LedgerLimits.MAX_NAME_LENGTH)
    val checkedName = Validation.requireOptionalName(name, LedgerLimits.MAX_NAME_LENGTH)
    val checkedFragment = AccountRules.requireMaskedIdentifier(accountFragment)
    Validation.requireAmount(emiAmount)
    principal?.let { Validation.requireAmount(it) }
    requireRange(firstEmiDate.year in MIN_YEAR..MAX_YEAR)
    requireRange(tenureMonths == null || tenureMonths <= LoanLimits.MAX_TENURE_MONTHS)
    requireRange(interestRateBps == null || interestRateBps in 0..LoanLimits.MAX_RATE_BPS)
    requireRange(emisBeforeTracking >= 0)
    // With the line above, this also keeps a tenure at 1 or more: EMIs paid before tracking are never below 0.
    requireRange(emisBeforeTracking < (tenureMonths ?: (LoanLimits.MAX_TENURE_MONTHS + 1)))
    return copy(lender = checkedLender, name = checkedName, accountFragment = checkedFragment)
}

private const val MIN_YEAR = 1
private const val MAX_YEAR = 9999

private fun requireRange(inRange: Boolean) {
    if (!inRange) throw LedgerError.InvalidRange()
}
