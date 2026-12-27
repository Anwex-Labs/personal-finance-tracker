package dev.imagh.pft.ledger.loan

import dev.imagh.pft.ledger.audit.AuditSource
import dev.imagh.pft.ledger.audit.AuditedWriter
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.ledger.transaction.LedgerTransaction
import dev.imagh.pft.ledger.transaction.TransactionRepository
import dev.imagh.pft.ledger.transaction.TransactionService
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.ledger.validation.Validation

/**
 * Ties a transaction to a loan, or frees it (PRD LN-1, LN-5; plan FD4, FD5): an expense is an **EMI** of a loan
 * ([linkEmi], `loan_id`) or a **purchase converted into** the loan ([markConverted], `neutralised_by_loan_id`).
 * The only writer of those two fields: [TransactionService] keeps whatever it finds there and refuses to turn a
 * linked expense into an income, and nothing else writes them. A concrete class, not an interface (one
 * implementation; FD17).
 *
 * **One audited UPDATE** of the transaction (entity `ledger_transaction`) per call, through
 * [AuditedWriter.update], which is its own single transaction (so this class needs no `TransactionRunner`). The
 * copy changes the two link fields only: the amount, the lines and the payment facts are untouched, so the sum
 * invariant is not in play. A call that changes nothing writes nothing.
 *
 * **Rules** (each checked before anything is written; a refused call writes no row and no audit entry):
 * - the transaction is live: [LedgerError.NotFound], or [LedgerError.Deleted] (`ledger_transaction`);
 * - a transfer leg is [LedgerError.IsTransfer]; an income is [LedgerError.NotLinkable];
 * - the loan is live: [LedgerError.NotFound] or [LedgerError.Deleted] (`loan`). A **closed** loan may be linked, for
 *   a last EMI recorded late;
 * - an EMI cannot also be a converted purchase: [markConverted] on an EMI and [linkEmi] on a converted purchase are
 *   [LedgerError.LoanLinked];
 * - a goal contribution cannot be a converted purchase ([markConverted] is [LedgerError.GoalLinked]); it can be an
 *   EMI;
 * - the same link again is a no-op; linking to another loan **moves** the link; [unlink] of an unlinked
 *   transaction is a no-op.
 *
 * It also has one read, [emiCount], which `:core:recurring` uses to start a late-added EMI schedule after the EMIs a
 * loan already has.
 *
 * The transaction detail calls it (F7a: link, convert, unlink), and catch-up in `:core:recurring` links the EMIs it
 * generates. Nothing here logs or puts user text in an error (CLAUDE.md §3.7).
 *
 * @param writer the audited write path.
 * @param transactions the transaction store.
 * @param loans the loan store, to check the loan.
 */
class LoanLinks(
    private val writer: AuditedWriter,
    private val transactions: TransactionRepository,
    private val loans: LoanRepository,
) {
    /**
     * Makes transaction [transactionId] an EMI of loan [loanId] (audited UPDATE of `loan_id`); of that loan
     * already: a no-op; of another loan: moved to this one.
     *
     * @param source who the audit entry is attributed to: [AuditSource.MANUAL] for the user; **only
     *   `:core:recurring` passes anything else** (RECURRING, for an EMI that catch-up generated unattended).
     * @return the transaction as now stored.
     * @throws LedgerError.NotFound / [LedgerError.Deleted] for an unknown or deleted transaction or loan.
     * @throws LedgerError.IsTransfer for a transfer leg, [LedgerError.NotLinkable] for an income.
     * @throws LedgerError.LoanLinked if it is a converted purchase.
     */
    suspend fun linkEmi(
        transactionId: TransactionId,
        loanId: LoanId,
        source: AuditSource = AuditSource.MANUAL,
    ): LedgerTransaction =
        writer.update(transactions, transactionId, source) { old ->
            requireLinkable(old, loanId)
            if (old.neutralisedByLoanId != null) throw LedgerError.LoanLinked()
            old.copy(loanId = loanId)
        }

    /**
     * Records that purchase [transactionId] was converted into loan [loanId] (audited UPDATE of
     * `neutralised_by_loan_id`); converted into that loan already: a no-op; into another: moved to this one. The
     * purchase then leaves totals, budgets and balances (FD6, a later PR).
     *
     * @return the transaction as now stored.
     * @throws LedgerError.NotFound / [LedgerError.Deleted] for an unknown or deleted transaction or loan.
     * @throws LedgerError.IsTransfer for a transfer leg, [LedgerError.NotLinkable] for an income.
     * @throws LedgerError.LoanLinked if it is an EMI.
     * @throws LedgerError.GoalLinked if it is a goal contribution (a converted purchase is never counted towards a
     *   goal, slice G GD5); remove it from the goal first.
     */
    suspend fun markConverted(
        transactionId: TransactionId,
        loanId: LoanId,
    ): LedgerTransaction =
        writer.update(transactions, transactionId) { old ->
            requireLinkable(old, loanId)
            if (old.loanId != null) throw LedgerError.LoanLinked()
            if (old.goalId != null) throw LedgerError.GoalLinked()
            old.copy(neutralisedByLoanId = loanId)
        }

    /**
     * Clears whichever link transaction [transactionId] has (audited UPDATE); an unlinked transaction is a no-op.
     * Works whether or not the loan still exists, so the link of a deleted loan can be removed.
     *
     * @return the transaction as now stored.
     * @throws LedgerError.NotFound / [LedgerError.Deleted] for an unknown or deleted transaction.
     */
    suspend fun unlink(transactionId: TransactionId): LedgerTransaction =
        writer.update(transactions, transactionId) { it.copy(loanId = null, neutralisedByLoanId = null) }

    /**
     * How many live EMIs loan [loanId] has: the live expenses linked to it by `loan_id`, which is exactly what
     * [LoanProgress.of] counts (a converted purchase, a deleted EMI and another loan's EMI are not counted). A read:
     * nothing is written. The loan need not exist or be live.
     *
     * @return the number of EMIs, 0 or more.
     */
    suspend fun emiCount(loanId: LoanId): Int = transactions.linkedToLoan(loanId).count { it.loanId == loanId }

    /** The checks both links share, in the order the refusals are specified. */
    private suspend fun requireLinkable(
        transaction: LedgerTransaction,
        loanId: LoanId,
    ) {
        when (transaction.type) {
            TransactionType.TRANSFER -> throw LedgerError.IsTransfer()
            TransactionType.INCOME -> throw LedgerError.NotLinkable()
            TransactionType.EXPENSE -> Validation.requireNotDeleted(loans.get(loanId), loans.entityType)
        }
    }
}
