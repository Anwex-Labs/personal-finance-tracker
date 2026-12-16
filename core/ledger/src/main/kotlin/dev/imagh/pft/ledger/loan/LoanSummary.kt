package dev.imagh.pft.ledger.loan

/**
 * One loan on the Loans list: the [loan] and how far it has got.
 *
 * @param loan the loan, open or closed.
 * @param progress its [LoanProgress], counted from its live linked EMIs at the moment of the read.
 */
data class LoanSummary(
    val loan: Loan,
    val progress: LoanProgress,
)
