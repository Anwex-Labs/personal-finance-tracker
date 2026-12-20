package dev.imagh.pft.app.ui.recurring

import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.recurring.RecurringRule
import java.time.LocalDate

/**
 * What the rule detail's buttons and rows can do; [RecurringDetailRoute] wires these to the ViewModel and to
 * navigation.
 *
 * @property onBack leaves the screen: the header's Back arrow.
 * @property onEdit opens the rule's edit form.
 * @property onOpenTransaction opens the transaction a date added.
 * @property onOpenSheet opens the confirm sheet for the next date or a waiting one.
 * @property onAction pauses, resumes, cancels or deletes the rule.
 * @property sheet what the open confirm sheet does (its fields, Confirm, Skip, Edit rule); the sheet is the list's
 *   shared one, which asks for the whole set, so the one that opens a sheet ([RecurringActions.openDue]) does nothing
 *   here: the detail opens it by date through [onOpenSheet].
 */
internal class RecurringDetailActions(
    val onBack: () -> Unit,
    val onEdit: () -> Unit,
    val onOpenTransaction: (TransactionId) -> Unit,
    val onOpenSheet: (LocalDate) -> Unit,
    val onAction: (DetailAction) -> Unit,
    val sheet: RecurringActions,
)

/**
 * Where the rule detail can go; the route wires these to the navigation host.
 *
 * @property back pops to where the detail was opened from.
 * @property edit opens the edit form of a rule.
 * @property editLoan opens the loan form of an EMI rule's loan: an EMI rule is edited only through its loan (slice F,
 *   plan FD9, §12 Q5), so [openEditor] sends it here instead of to [edit].
 * @property openTransaction opens a transaction's detail.
 * @property notFound pops back because the rule does not exist (unknown, deleted, or a malformed id): the screen
 *   underneath says so.
 * @property deleted pops back because the rule was deleted from here: the screen underneath offers Undo.
 */
internal class RecurringDetailNavigation(
    val back: () -> Unit,
    val edit: (RecurringRuleId) -> Unit,
    val editLoan: (LoanId) -> Unit,
    val openTransaction: (TransactionId) -> Unit,
    val notFound: () -> Unit,
    val deleted: (RecurringRuleId) -> Unit,
) {
    /** Opens where [rule] is edited: the loan form for an EMI rule, the rule form for any other. */
    fun openEditor(rule: RecurringRule) {
        val loan = rule.loanId
        if (loan != null) editLoan(loan) else edit(rule.meta.id)
    }
}
