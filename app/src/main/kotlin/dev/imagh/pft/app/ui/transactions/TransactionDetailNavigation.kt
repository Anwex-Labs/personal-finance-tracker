package dev.imagh.pft.app.ui.transactions

/**
 * Where the detail can go.
 *
 * @property onBack leaves the screen.
 * @property onEdit opens the edit form for a transaction id.
 * @property onSplit opens the edit form with its items section for a transaction id.
 * @property onNotFound leaves because the transaction no longer exists; the screen underneath says so.
 * @property onDeleted leaves after a delete, handing the deleted id to the screen underneath, which offers Undo.
 * @property links where the loan and goal parts go (slices F7a and G6b).
 */
internal class TransactionDetailNavigation(
    val onBack: () -> Unit,
    val onEdit: (String) -> Unit,
    val onSplit: (String) -> Unit,
    val onNotFound: () -> Unit,
    val onDeleted: (String) -> Unit,
    val links: DetailLinkNavigation,
)

/**
 * Where the detail's link parts can go: the navigation side of [DetailLinks].
 *
 * @property loans where the loan parts go.
 * @property goals where the goal parts go.
 */
internal class DetailLinkNavigation(
    val loans: DetailLoanNavigation,
    val goals: DetailGoalNavigation,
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

/**
 * Where the detail's goal parts can go (slice G6b, plan GD12).
 *
 * @property onOpenGoal opens the detail of a goal, by its id.
 * @property onNewGoal opens the form for a new goal.
 */
internal class DetailGoalNavigation(
    val onOpenGoal: (String) -> Unit,
    val onNewGoal: () -> Unit,
)

/**
 * What screens pushed from the detail left in its entry's saved state, and how the detail says it is done with it.
 *
 * @property transactionMissing true when the edit form found the transaction gone: the detail leaves too.
 * @property goal what a goal's detail left: the goal it could not find, or the one it deleted (which the detail offers
 *   to undo).
 */
internal class DetailReturned(
    val transactionMissing: Boolean,
    val goal: Returned,
)
