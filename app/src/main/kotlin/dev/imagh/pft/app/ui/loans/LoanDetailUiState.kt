package dev.imagh.pft.app.ui.loans

import dev.imagh.pft.app.log.EntityAction
import dev.imagh.pft.app.ui.recurring.ConfirmSheetState
import dev.imagh.pft.app.ui.transactions.NameLookups
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.loan.LoanDetail
import dev.imagh.pft.ledger.query.LedgerEntry
import dev.imagh.pft.recurring.RuleDetail
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * One consistent read of a loan's detail (slice F6c, plan FD8, FD11): what core's `LoanOverview.detail` found, the
 * loan's live EMI rule with its next date, the EMIs and converted purchases as ledger entries (a row needs their
 * lines), and the names a row points at.
 *
 * @property detail the loan, its progress, its newest EMIs, how many EMIs it has in all and its converted purchases.
 * @property schedule the loan's live EMI rule with its next date, or null when it has none (never scheduled, or
 *   the schedule was deleted with the loan and the loan restored: the rule comes back with it).
 * @property emis [LoanDetail.emis] as entries, newest first, in the same order.
 * @property converted [LoanDetail.converted] as entries, in the same order.
 * @property names the accounts, categories and tags a row or the schedule fact points at, archived ones included.
 * @property history the audit rows behind the History section and the names they need, read in the same transaction
 *   (F6d, plan FD14); null only for a read built by hand, which draws no History.
 */
internal data class LoanDetailRead(
    val detail: LoanDetail,
    val schedule: RuleDetail?,
    val emis: List<LedgerEntry.Single>,
    val converted: List<LedgerEntry.Single>,
    val names: NameLookups,
    val history: LoanHistoryRead? = null,
) {
    /**
     * Whether "Set up EMI schedule" is offered (plan F6c): an open loan with no live EMI rule and EMIs still to
     * pay. `progress.allPaid` is `paidCount >= tenure`, so "15 of 12 paid" is as much "all paid" as 12 of 12, and a
     * loan with no tenure is never all paid (it can always take a schedule). A closed loan has no running schedule
     * to set up: it is reopened first. Core's `addSchedule` refuses exactly these cases too.
     */
    val canSetUpSchedule: Boolean
        get() = !detail.loan.isClosed && schedule == null && !detail.progress.allPaid
}

/** How the detail ended, as far as the screen is concerned: it pops back, once. */
internal sealed interface LoanDetailOutcome {
    /** The id names no live loan (unknown, deleted, malformed, or deleted from elsewhere): pop with a fixed notice. */
    data object NotFound : LoanDetailOutcome

    /** The loan was deleted from here: pop back to the Loans list, which offers Undo for [loanId]. */
    data class Deleted(
        val loanId: LoanId,
    ) : LoanDetailOutcome
}

/** What the loan detail's overflow can do to the loan; [LoanDetailViewModel.onAction] takes one. */
internal sealed interface LoanAction {
    /** Closes an open loan: its schedule stops. */
    data object Close : LoanAction

    /** Opens a closed loan again: its schedule resumes. */
    data object Reopen : LoanAction

    /** Deletes the loan and its schedule (a tombstone); the detail then leaves with [LoanDetailOutcome.Deleted]. */
    data object Delete : LoanAction
}

/**
 * Everything the loan detail shows. Nothing is drawn until [loaded].
 *
 * @property loaded false until the first read finishes, so nothing flashes.
 * @property today the day the read was made for (the clock's zone).
 * @property zone the user's zone (the clock's).
 * @property read what the last read found; null before it and when the loan is not found.
 * @property sheet the open confirm sheet (the next EMI), or null.
 * @property working an action on the loan is in flight: its buttons are disabled.
 * @property failedAction the action that failed unexpectedly and has not been shown yet; the screen shows the
 *   action's fixed "Couldn't ... Try again." message and calls [LoanDetailViewModel.failureShown].
 * @property outcome set once when the screen must pop back; null while it stays.
 */
internal data class LoanDetailUiState(
    val loaded: Boolean = false,
    val today: LocalDate = LocalDate.ofEpochDay(0),
    val zone: ZoneId = ZoneOffset.UTC,
    val read: LoanDetailRead? = null,
    val sheet: ConfirmSheetState? = null,
    val working: Boolean = false,
    val failedAction: EntityAction? = null,
    val outcome: LoanDetailOutcome? = null,
)
