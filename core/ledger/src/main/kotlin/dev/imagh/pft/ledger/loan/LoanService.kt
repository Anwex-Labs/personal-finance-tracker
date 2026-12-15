package dev.imagh.pft.ledger.loan

import dev.imagh.pft.ledger.audit.AuditedWriter
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.ids.Uuid7
import dev.imagh.pft.ledger.validation.LedgerError
import java.time.LocalDate

/**
 * Loans (PRD LN-1): create, edit, close, reopen, delete, restore and read one. A concrete service: it states the
 * loan's rules and leaves the transaction, attribution and audit trail to [AuditedWriter] (every write here is
 * one of its single-transaction calls, so the service needs no `TransactionRunner` of its own). Seven functions
 * only.
 *
 * **The app does not call this directly for a loan's lifecycle.** It calls `LoanScheduleService` in
 * `:core:recurring` (a later PR), which also keeps the loan's EMI schedule in step (close cancels it, delete
 * tombstones it). Calling [close], [delete] and the rest from the UI would leave the schedule running. M1b's
 * discovery will call [create].
 *
 * **Rules** (checked before anything is written, so a refused call writes no row and no audit entry): see
 * [LoanDraft.validated]. Names are not unique. [LoanEdit] has no first EMI date and no EMIs paid before tracking:
 * both are fixed at creation (plan §12 Q4).
 *
 * **Lifecycle.** A loan is closed ([close]) and reopened ([reopen]), not archived. Delete is a tombstone and
 * [restore] undoes it (INT-3). Each call is idempotent and audited; one that changes nothing writes nothing.
 * **No call touches a linked transaction**: the EMIs of a deleted loan stay as expenses (plan §12 Q7).
 *
 * Nothing here logs or puts user text in an error (CLAUDE.md §3.7).
 *
 * @param writer the audited write path.
 * @param loans the loan store.
 * @param ids source of new loan ids.
 */
class LoanService(
    private val writer: AuditedWriter,
    private val loans: LoanRepository,
    private val ids: Uuid7,
) {
    /**
     * Creates a loan from [draft] and audits a CREATE.
     *
     * @throws LedgerError for any refusal listed on [LoanDraft.validated]; nothing is written.
     * @throws LedgerError.NotInitialised before first-run setup.
     */
    suspend fun create(draft: LoanDraft): Loan {
        val valid = draft.validated()
        return writer.create(loans, LoanId(ids.next())) { meta ->
            Loan(
                meta = meta,
                lender = valid.lender,
                name = valid.name,
                accountFragment = valid.accountFragment,
                emiAmount = valid.emiAmount,
                firstEmiDate = valid.firstEmiDate,
                tenureMonths = valid.tenureMonths,
                emisBeforeTracking = valid.emisBeforeTracking,
                principal = valid.principal,
                interestRateBps = valid.interestRateBps,
                closedOn = null,
            )
        }
    }

    /**
     * Replaces the editable parts of loan [id] with [edit] and audits an UPDATE listing only the fields that
     * changed; an edit that changes nothing writes nothing. Works on a closed loan. The first EMI date and the
     * EMIs paid before tracking are never changed.
     *
     * @throws LedgerError.NotFound / [LedgerError.Deleted] for an unknown or deleted loan.
     * @throws LedgerError for any refusal listed on [LoanEdit.validated]; nothing is written.
     */
    suspend fun edit(
        id: LoanId,
        edit: LoanEdit,
    ): Loan = writer.update(loans, id) { old -> old.applying(edit.validated(old)) }

    /**
     * Closes loan [id] on [today] (audited UPDATE of `closed_on`); already closed is a no-op that keeps the first
     * date.
     *
     * @throws LedgerError.NotFound / [LedgerError.Deleted] for an unknown or deleted loan.
     */
    suspend fun close(
        id: LoanId,
        today: LocalDate,
    ): Loan = writer.update(loans, id) { if (it.isClosed) it else it.copy(closedOn = today) }

    /**
     * Makes closed loan [id] open again (audited UPDATE of `closed_on`); not closed is a no-op.
     *
     * @throws LedgerError.NotFound / [LedgerError.Deleted] for an unknown or deleted loan.
     */
    suspend fun reopen(id: LoanId): Loan = writer.update(loans, id) { it.copy(closedOn = null) }

    /**
     * Deletes loan [id] as a tombstone (audited DELETE); already deleted is a no-op. Linked transactions are
     * not touched.
     *
     * @throws LedgerError.NotFound for an unknown loan.
     */
    suspend fun delete(id: LoanId): Loan = writer.delete(loans, id)

    /**
     * Brings a deleted loan back (audited RESTORE), closed or open as it was; not deleted is a no-op.
     *
     * @throws LedgerError.NotFound for an unknown loan.
     */
    suspend fun restore(id: LoanId): Loan = writer.restore(loans, id)

    /** The loan [id], open or closed, or null if it is unknown or deleted. */
    suspend fun get(id: LoanId): Loan? = loans.getLive(id)
}
