package dev.imagh.pft.app.ui.loans

import dev.imagh.pft.app.ui.recurring.RecurringActions
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.ids.TransactionId
import java.time.LocalDate

/**
 * What the loan detail's buttons and rows can do; [LoanDetailRoute] wires these to the ViewModel and to navigation.
 *
 * @property onBack leaves the screen: the header's Back arrow.
 * @property onEdit opens the loan's form: with `scheduleOnly` false the ordinary edit form (Edit), with it true the
 *   form in schedule mode, to give the loan an EMI schedule ("Set up EMI schedule").
 * @property onOpenTransaction opens the detail of an EMI or of the purchase converted into the loan.
 * @property onOpenSheet opens the confirm sheet for the next EMI.
 * @property onAction closes, reopens or deletes the loan.
 * @property sheet what the open confirm sheet does (its fields, Confirm, Skip). The sheet is the Recurring screens'
 *   shared one, which asks for the whole set, so the one that opens a sheet ([RecurringActions.openDue]) does nothing
 *   here: the detail opens it by date through [onOpenSheet].
 */
internal class LoanDetailActions(
    val onBack: () -> Unit,
    val onEdit: (scheduleOnly: Boolean) -> Unit,
    val onOpenTransaction: (TransactionId) -> Unit,
    val onOpenSheet: (LocalDate) -> Unit,
    val onAction: (LoanAction) -> Unit,
    val sheet: RecurringActions,
)

/**
 * Where the loan detail can go; the route wires these to the navigation host.
 *
 * @property back pops to where the detail was opened from.
 * @property edit opens the loan form for a loan.
 * @property setUpSchedule opens the loan form for a loan, only to give it an EMI schedule.
 * @property openTransaction opens a transaction's detail.
 * @property notFound pops back because the loan does not exist (unknown, deleted, or a malformed id): the Loans list
 *   says so.
 * @property deleted pops back because the loan was deleted from here: the Loans list offers Undo.
 */
internal class LoanDetailNavigation(
    val back: () -> Unit,
    val edit: (LoanId) -> Unit,
    val setUpSchedule: (LoanId) -> Unit,
    val openTransaction: (TransactionId) -> Unit,
    val notFound: () -> Unit,
    val deleted: (LoanId) -> Unit,
)
