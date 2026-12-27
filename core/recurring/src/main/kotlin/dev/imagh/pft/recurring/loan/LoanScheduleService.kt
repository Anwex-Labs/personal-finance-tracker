package dev.imagh.pft.recurring.loan

import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.ledger.loan.Loan
import dev.imagh.pft.ledger.loan.LoanDraft
import dev.imagh.pft.ledger.loan.LoanEdit
import dev.imagh.pft.ledger.loan.LoanLinks
import dev.imagh.pft.ledger.loan.LoanService
import dev.imagh.pft.ledger.tx.TransactionRunner
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.recurring.RecurringRule
import dev.imagh.pft.recurring.RecurringService
import java.time.LocalDate

/** The kind of record, for errors (never a name). */
private const val LOAN = "loan"

/**
 * A loan and its EMI schedule, kept in step (slice F, plan FD11): **the app's one entry for creating, editing,
 * closing, reopening, deleting, restoring and reading a loan's schedule**. **No `ui/` code calls [LoanService]
 * directly** for those: calling its `close` or `delete` would leave the schedule running (FD3), so the reviewer
 * checks there is no such caller. M1b's discovery calls `LoanService.create` and has no schedule.
 *
 * Each function is **one `runner.inTransaction`** (it nests), so the loan, its rule and a converted purchase are
 * written together or not at all: a rule that is refused, or a store that fails after the loan was written, leaves
 * no loan row and no audit entry. A concrete class (CLAUDE.md abstraction bar): it composes [LoanService],
 * [LoanLinks], [RecurringService] and [EmiRuleWriter], and holds no rule of its own beyond what composing them
 * needs.
 *
 * **How the schedule follows the loan** (the rule is [dev.imagh.pft.recurring.RuleKind.EMI], which
 * [RecurringService] refuses to edit, delete or restore):
 * - [close] cancels the rule since the closing day and [reopen] resumes it, recording the dates inside the closure
 *   as skipped so they stay visible (plan §12 Q8). Both use [RecurringService]'s own status functions.
 * - [delete] tombstones the loan and its live rule, and [restore] brings back the loan and **every deleted EMI
 *   rule of that loan** (exact, because nothing else deletes an EMI rule), both through [EmiRuleWriter].
 * - [edit] re-syncs the rule's name, amount and count to the loan; EMIs already created are never touched.
 * - A loan whose EMIs are all paid is **not** closed by itself (no silent state change): the detail offers
 *   "Close loan".
 * A loan with no schedule works throughout.
 *
 * Nothing here logs or puts user text in an error (CLAUDE.md §3.7).
 *
 * @param runner the transaction every function runs in.
 * @param loans the loan's own writes.
 * @param links marks a converted purchase when a loan is created from one.
 * @param recurring the rule's status changes (cancel, resume).
 * @param emiRules the rule's create, sync, delete, restore and lookup.
 */
class LoanScheduleService(
    private val runner: TransactionRunner,
    private val loans: LoanService,
    private val links: LoanLinks,
    private val recurring: RecurringService,
    private val emiRules: EmiRuleWriter,
) {
    /**
     * Creates the loan from [draft], then its EMI rule when [schedule] is set, then marks [convertedPurchase] as
     * converted into it when set. Anything refused anywhere writes nothing.
     *
     * @param today the date the schedule's "start at most 366 days back" limit is measured from.
     * @throws LedgerError for any refusal of [LoanService.create], [EmiRuleWriter.create] or
     *   [LoanLinks.markConverted] (a purchase that is unknown, deleted, an income, a transfer leg, an EMI or a
     *   goal contribution (`GoalLinked`)).
     * @throws IllegalStateException if a schedule is asked for and the Loan EMI category is missing.
     */
    suspend fun create(
        draft: LoanDraft,
        schedule: EmiSchedule?,
        convertedPurchase: TransactionId?,
        today: LocalDate,
    ): Loan =
        runner.inTransaction {
            val loan = loans.create(draft)
            schedule?.let { emiRules.create(loan, it, today) }
            convertedPurchase?.let { links.markConverted(it, loan.meta.id) }
            loan
        }

    /**
     * Applies [edit] to loan [id], then brings its live EMI rule in line (name, amount, count, and the account
     * and mode of [schedule] when it is given; a rule keeps its own account and mode when it is not). A loan with
     * no rule is only edited: this never creates one ([addSchedule] does).
     *
     * @throws LedgerError for any refusal of [LoanService.edit] or [EmiRuleWriter.sync]; nothing is written.
     */
    suspend fun edit(
        id: LoanId,
        edit: LoanEdit,
        schedule: EmiSchedule?,
    ): Loan =
        runner.inTransaction {
            val loan = loans.edit(id, edit)
            liveRuleOf(id)?.let { emiRules.sync(it, loan, schedule ?: EmiSchedule(it.accountId, it.mode)) }
            loan
        }

    /**
     * Gives loan [id], which has no live EMI rule, one (audited CREATE), **starting after the EMIs it already
     * has**: `paid` is the loan's `emisBeforeTracking` plus the number of live EMIs linked to it (`loanId`; a
     * purchase converted into the loan is not one), the rule starts on the first schedule date after those
     * (`AnchoredDates.monthsFrom(firstEmiDate, paid)`, anchor day kept as for a new loan) and has `tenure - paid`
     * EMIs, or no count with no tenure. So catch-up never adds an EMI the user already paid by hand, and progress
     * never passes the tenure. With no EMIs linked it is exactly what a new loan's schedule is.
     *
     * The linked EMIs are **counted, not dated**: an EMI paid a few days early or late must not move the next date
     * (the latest EMI's date could, and would duplicate). The "start at most 366 days back" limit applies to that
     * new start, so a loan whose old start was refused can be given its schedule once enough of its EMIs are linked.
     * The rule is the one [emiRecurrence] describes, which the loan form previews for an existing loan with
     * `emisBeforeTracking` plus the loan's EMI count.
     *
     * @return the new rule.
     * @throws LedgerError.NotFound for an unknown or deleted loan.
     * @throws LedgerError.InvalidRange for a loan that already has a live rule, **or is closed** (reopen it
     *   first: a closed loan has no running schedule), or whose first unpaid EMI is too long ago, or **whose EMIs
     *   are all paid** (`paid` reaches the tenure: there is nothing left to schedule, so the detail does not offer
     *   it).
     * @throws LedgerError.NotFound / [LedgerError.Deleted] / [LedgerError.Archived] for an account that cannot be
     *   used.
     */
    suspend fun addSchedule(
        id: LoanId,
        schedule: EmiSchedule,
        today: LocalDate,
    ): RecurringRule =
        runner.inTransaction {
            val loan = loans.get(id) ?: throw LedgerError.NotFound(LOAN)
            if (loan.isClosed) throw LedgerError.InvalidRange()
            emiRules.create(loan, schedule, today, links.emiCount(id))
        }

    /**
     * Closes loan [id] on [today] and cancels its live EMI rule since [today]; both are no-ops when already so.
     *
     * @throws LedgerError.NotFound / [LedgerError.Deleted] for an unknown or deleted loan.
     */
    suspend fun close(
        id: LoanId,
        today: LocalDate,
    ): Loan =
        runner.inTransaction {
            val loan = loans.close(id, today)
            liveRuleOf(id)?.let { recurring.cancel(it.meta.id, today) }
            loan
        }

    /**
     * Opens closed loan [id] again and resumes its live EMI rule, which records the due dates inside the closure
     * as skipped (see [RecurringService.resume]). A loan that is not closed is a no-op for **both**, so a rule the
     * user paused stays paused.
     *
     * @param today the day the loan is reopened, which ends the closure.
     * @throws LedgerError.NotFound / [LedgerError.Deleted] for an unknown or deleted loan.
     */
    suspend fun reopen(
        id: LoanId,
        today: LocalDate,
    ): Loan =
        runner.inTransaction {
            val wasClosed = loans.get(id)?.isClosed == true
            val loan = loans.reopen(id)
            if (wasClosed) liveRuleOf(id)?.let { recurring.resume(it.meta.id, today) }
            loan
        }

    /**
     * Deletes loan [id] and its live EMI rule as tombstones (audited DELETE each). Linked transactions stay
     * (plan §12 Q7). Already deleted: a no-op.
     *
     * @throws LedgerError.NotFound for an unknown loan.
     */
    suspend fun delete(id: LoanId): Loan =
        runner.inTransaction {
            val rule = liveRuleOf(id)
            val loan = loans.delete(id)
            rule?.let { emiRules.delete(it) }
            loan
        }

    /**
     * Brings loan [id] back and **every deleted EMI rule of that loan** (audited RESTORE each), in id order, as
     * they were; a rule that is live is left alone (restoring it writes nothing). Not deleted: a no-op. More than
     * one deleted rule is unreachable through the app (create refuses a second live rule and a deleted loan takes
     * no new one), so the loop is exactness, not a supported state.
     *
     * @throws LedgerError.NotFound for an unknown loan.
     */
    suspend fun restore(id: LoanId): Loan =
        runner.inTransaction {
            val loan = loans.restore(id)
            emiRules.ofLoan(id).forEach { emiRules.restore(it) }
            loan
        }

    /** The live EMI rule of loan [id], whatever its status (a closed loan's is cancelled), or null if it has none. */
    suspend fun scheduleOf(id: LoanId): RecurringRule? = runner.inTransaction { liveRuleOf(id) }

    private suspend fun liveRuleOf(id: LoanId): RecurringRule? = emiRules.ofLoan(id).firstOrNull { !it.meta.isDeleted }
}
