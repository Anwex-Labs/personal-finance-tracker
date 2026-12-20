package dev.imagh.pft.ledger.loan

import dev.imagh.pft.ledger.entity.EntityMeta
import dev.imagh.pft.ledger.entity.LedgerEntity
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.validation.LedgerLimits
import dev.imagh.pft.money.Paise
import java.time.LocalDate

/**
 * A borrowing repaid in monthly EMIs (slice F, PRD LN-1): a home loan, a car loan, a phone on EMI. The loan holds
 * the facts the user typed; what is **paid** is never stored (INT-6): each EMI is an ordinary expense linked to
 * the loan, and [LoanProgress] counts them when asked.
 *
 * Built only by [LoanService], which validates and trims what the user typed; a stored row is rebuilt through
 * this constructor, so the parts are checked here too and **construction fails closed** with
 * `IllegalArgumentException` (a fixed message that names no value) when they disagree.
 *
 * The loan's [firstEmiDate] and [emisBeforeTracking] are fixed at creation: they decide the dates of the EMI
 * schedule (plan §12 Q4), so [LoanEdit] cannot change them. A loan is **closed**, never archived
 * (`meta.archivedAt` stays null): [closedOn] is the day it was closed, null while it is open.
 *
 * @param lender who lent the money, trimmed, 1 to [LedgerLimits.MAX_NAME_LENGTH] characters.
 * @param name what the user calls it ("Home loan"), or null; the same limit. Not unique.
 * @param accountFragment the last four digits of the loan account, or null. Sensitive: never logged
 *   (CLAUDE.md §3.7).
 * @param emiAmount the monthly instalment in paise, positive, at most [LedgerLimits.MAX_AMOUNT].
 * @param firstEmiDate the date of the loan's first EMI ever (years 1 to 9999), whether or not it is tracked here.
 * @param tenureMonths how many EMIs there are in all, 1 to [LoanLimits.MAX_TENURE_MONTHS], or null if unknown.
 * @param emisBeforeTracking how many EMIs were paid before tracking began: at least 0 and fewer than the tenure
 *   (at most [LoanLimits.MAX_TENURE_MONTHS] when there is no tenure).
 * @param principal the amount borrowed in paise (positive), or null.
 * @param interestRateBps the yearly rate in basis points (hundredths of a percent, 0 to
 *   [LoanLimits.MAX_RATE_BPS]), or null. 0 is a no-cost EMI. Integer, never a float (INT-1).
 * @param closedOn the day the loan was closed, or null while it is open.
 */
data class Loan(
    override val meta: EntityMeta<LoanId>,
    val lender: String,
    val name: String?,
    val accountFragment: String?,
    val emiAmount: Paise,
    val firstEmiDate: LocalDate,
    val tenureMonths: Int?,
    val emisBeforeTracking: Int,
    val principal: Paise?,
    val interestRateBps: Int?,
    val closedOn: LocalDate?,
) : LedgerEntity<LoanId, Loan> {
    init {
        require(emisBeforeTracking >= 0) { "EMIs paid before tracking cannot be negative" }
        require(tenureMonths == null || tenureMonths <= LoanLimits.MAX_TENURE_MONTHS) { "The tenure is too long" }
        // Also keeps the tenure at 1 or more: EMIs paid before tracking are never below 0.
        require(emisBeforeTracking < (tenureMonths ?: (LoanLimits.MAX_TENURE_MONTHS + 1))) {
            "EMIs paid before tracking must be fewer than the tenure"
        }
        require(interestRateBps == null || interestRateBps in 0..LoanLimits.MAX_RATE_BPS) {
            "The interest rate is out of range"
        }
        require(emiAmount.value in 1..LedgerLimits.MAX_AMOUNT.value) { "The EMI amount is out of range" }
        require(principal == null || principal.value in 1..LedgerLimits.MAX_AMOUNT.value) {
            "The principal is out of range"
        }
    }

    override val auditType = "loan"

    /** What a loan is called on screen and on each EMI it schedules: its [name], else its [lender]. */
    val displayName: String get() = name ?: lender

    /** Whether the loan has been closed. */
    val isClosed: Boolean get() = closedOn != null

    /**
     * Every column under its name: enums by name, dates as ISO text, amounts in paise as text (null where the
     * part is absent).
     */
    override fun auditFields(): Map<String, String?> =
        mapOf(
            "lender" to lender,
            "name" to name,
            "account_fragment" to accountFragment,
            "emi_amount" to emiAmount.value.toString(),
            "first_emi_date" to firstEmiDate.toString(),
            "tenure_months" to tenureMonths?.toString(),
            "emis_before_tracking" to emisBeforeTracking.toString(),
            "principal" to principal?.value?.toString(),
            "interest_rate_bps" to interestRateBps?.toString(),
            "closed_on" to closedOn?.toString(),
        )

    override fun withMeta(meta: EntityMeta<LoanId>) = copy(meta = meta)
}
