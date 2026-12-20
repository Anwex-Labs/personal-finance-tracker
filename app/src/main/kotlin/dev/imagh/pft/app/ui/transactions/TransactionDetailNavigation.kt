package dev.imagh.pft.app.ui.transactions

/**
 * Where the detail can go.
 *
 * @property onBack leaves the screen.
 * @property onEdit opens the edit form for a transaction id.
 * @property onSplit opens the edit form with its items section for a transaction id.
 * @property onNotFound leaves because the transaction no longer exists; the screen underneath says so.
 * @property onDeleted leaves after a delete, handing the deleted id to the screen underneath, which offers Undo.
 * @property loans where the loan parts go (slice F7a).
 */
internal class TransactionDetailNavigation(
    val onBack: () -> Unit,
    val onEdit: (String) -> Unit,
    val onSplit: (String) -> Unit,
    val onNotFound: () -> Unit,
    val onDeleted: (String) -> Unit,
    val loans: DetailLoanNavigation,
)

/**
 * Where the detail's loan parts can go (slice F7a, plan FD13). Both ids are handed over as text.
 *
 * @property onOpenLoan opens the detail of a loan, by its id.
 * @property onNewLoan opens the loan form filled in from a purchase, by the transaction's id.
 */
internal class DetailLoanNavigation(
    val onOpenLoan: (String) -> Unit,
    val onNewLoan: (String) -> Unit,
)
