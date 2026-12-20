package dev.imagh.pft.ledger.loan

import dev.imagh.pft.ledger.transaction.LedgerTransaction

/**
 * Everything a loan's detail shows (plan FD8), read at one moment.
 *
 * @param loan the loan, open or closed.
 * @param progress its [LoanProgress], counted from **all** its live EMIs, not only the ones in [emis].
 * @param emis the newest [LoanLimits.DETAIL_ROWS] live EMIs (expenses with `loanId` equal to the loan), newest
 *   payment first; EMIs paid at the same moment are ordered by transaction id, ascending.
 * @param emiCount how many live EMIs the loan has in all, so the screen can say "and n earlier".
 * @param converted the live purchases converted into this loan (`neutralisedByLoanId` equal to it), in the same
 *   order as [emis]. A converted purchase is not an EMI: it is in neither [emis], [emiCount] nor [progress].
 */
data class LoanDetail(
    val loan: Loan,
    val progress: LoanProgress,
    val emis: List<LedgerTransaction>,
    val emiCount: Int,
    val converted: List<LedgerTransaction>,
)
