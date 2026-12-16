package dev.imagh.pft.ledger.loan

import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.transaction.LedgerTransaction
import dev.imagh.pft.ledger.transaction.TransactionRepository
import dev.imagh.pft.ledger.tx.TransactionRunner
import dev.imagh.pft.ledger.validation.Validation

/**
 * The reads behind the Loans list and a loan's detail (plan FD8). Each is one transaction, so a screen sees one
 * consistent moment, and **none writes anything**. What is paid is never stored (INT-6): progress is counted from
 * the live transactions linked to each loan at the time of the read, so a deleted EMI drops out and a restored one
 * returns. A deleted loan is on no list and has no detail.
 *
 * The list reads each loan's links in turn (one query per loan): a household has a handful of loans, so a single
 * joined read would only add a second path to keep in step.
 *
 * Every order ends in an id, so equal names and equal moments never reorder between reads. Nothing here logs or
 * puts user text in an error (CLAUDE.md §3.7).
 *
 * @param runner the transaction each read runs in.
 * @param loans the loan store.
 * @param transactions the transaction store, read through [TransactionRepository.linkedToLoan].
 */
class LoanOverview(
    private val runner: TransactionRunner,
    private val loans: LoanRepository,
    private val transactions: TransactionRepository,
) {
    /** The open and the closed loans, each with its progress. */
    suspend fun lists(): LoanLists =
        runner.inTransaction {
            val (closed, open) =
                loans
                    .allLive()
                    .sortedWith(LOAN_ORDER)
                    .map { loan -> LoanSummary(loan, LoanProgress.of(loan, emisOf(loan.meta.id))) }
                    .partition { it.loan.isClosed }
            LoanLists(open = open, closed = closed)
        }

    /**
     * The detail of loan [id], open or closed, or null if the loan is unknown or deleted.
     *
     * @param id the loan.
     */
    suspend fun detail(id: LoanId): LoanDetail? =
        runner.inTransaction {
            loans.getLive(id)?.let { loan ->
                val linked = transactions.linkedToLoan(id)
                val emis = linked.filter { it.loanId == id }.sortedWith(NEWEST_FIRST)
                LoanDetail(
                    loan = loan,
                    progress = LoanProgress.of(loan, emis),
                    emis = emis.take(LoanLimits.DETAIL_ROWS),
                    emiCount = emis.size,
                    converted = linked.filter { it.neutralisedByLoanId == id }.sortedWith(NEWEST_FIRST),
                )
            }
        }

    /** The live EMIs of [id]: the linked expenses with `loanId`, never the converted purchase. */
    private suspend fun emisOf(id: LoanId): List<LedgerTransaction> =
        transactions.linkedToLoan(id).filter { it.loanId == id }

    private companion object {
        val LOAN_ORDER: Comparator<Loan> =
            compareBy<Loan>({ Validation.nameKey(it.displayName) }, { it.meta.id.value })

        /** Newest payment first; the same moment by transaction id ascending, as the history reads do. */
        val NEWEST_FIRST: Comparator<LedgerTransaction> =
            compareByDescending<LedgerTransaction> { it.occurredAt }.thenBy { it.meta.id.value }
    }
}
