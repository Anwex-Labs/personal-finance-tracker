package dev.imagh.pft.app.ui.transactions

import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.ledger.loan.LoanLinks
import dev.imagh.pft.ledger.loan.LoanOverview
import dev.imagh.pft.ledger.loan.LoanService
import dev.imagh.pft.ledger.transaction.LedgerTransaction

/**
 * The "Loan" fact of a transaction's detail (slice F7a, plan FD13): the loan an expense is an EMI of, or was
 * converted into.
 *
 * @property loanId the loan's id, carried so a tap can open it.
 * @property name the loan's display name (a closed loan is still named), or null when the loan is deleted (or was
 *   never stored): the fact then reads "deleted loan" and is not tappable.
 * @property converted true for a purchase converted into the loan ("Converted to EMI · iPhone EMI"), false for an EMI
 *   of it ("EMI · Home loan").
 */
internal data class LoanFact(
    val loanId: String,
    val name: String?,
    val converted: Boolean,
) {
    /** A tap opens the loan's detail, unless the loan is gone. */
    val tappable: Boolean get() = name != null
}

/**
 * One loan the picker offers.
 *
 * @property id the loan's id.
 * @property name the loan's display name (its name, else its lender).
 */
internal data class LoanChoice(
    val id: String,
    val name: String,
)

/**
 * The detail screen's way to loans (slice F7a): what the "Loan" fact names, which open loans the picker offers, and
 * the three writes, all through `LoanLinks`, the only writer of a transaction's loan fields. [DetailStore] reaches it
 * through [DetailLinks]. It adds no rule of its own (core validates each write), and nothing here logs.
 *
 * @param links links an expense to a loan as an EMI or as a converted purchase, and unlinks it.
 * @param loans reads a live loan, to name the one a transaction points at.
 * @param overview lists the loans, for the picker.
 */
internal class DetailLoans(
    private val links: LoanLinks,
    private val loans: LoanService,
    private val overview: LoanOverview,
) {
    /** The loan fact of [transaction], or null when it has no link. */
    suspend fun factOf(transaction: LedgerTransaction): LoanFact? {
        val id = transaction.loanId ?: transaction.neutralisedByLoanId ?: return null
        return LoanFact(id.value, loans.get(id)?.displayName, converted = transaction.loanId == null)
    }

    /** The open loans, by name ignoring case then by id (core's order): what Link and Convert offer. */
    suspend fun openLoans(): List<LoanChoice> =
        overview.lists().open.map { LoanChoice(it.loan.meta.id.value, it.loan.displayName) }

    /** Makes [transaction] an EMI of [loan]. */
    suspend fun link(
        transaction: TransactionId,
        loan: LoanId,
    ) {
        links.linkEmi(transaction, loan)
    }

    /**
     * Marks [transaction] as converted into [loan]. Core refuses a goal contribution (`GoalLinked`), which a stale
     * screen can still send; the ViewModel shows its fixed message.
     */
    suspend fun convert(
        transaction: TransactionId,
        loan: LoanId,
    ) {
        links.markConverted(transaction, loan)
    }

    /** Clears whichever link [transaction] has. */
    suspend fun unlink(transaction: TransactionId) {
        links.unlink(transaction)
    }
}
