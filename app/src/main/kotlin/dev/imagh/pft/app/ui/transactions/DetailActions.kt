package dev.imagh.pft.app.ui.transactions

/**
 * What the detail screen can do; the route wires these to the ViewModel and to navigation.
 *
 * @property onBack leaves the screen.
 * @property onEdit opens the edit form.
 * @property onSplit opens the edit form with its items section (only offered for a single-item transaction).
 * @property onVerify marks the transaction verified (only offered when it is unverified).
 * @property onDelete deletes the transaction.
 * @property loans what the loan fact, the overflow and the loan picker do (slice F7a); none by default, for a screen
 *   drawn with no loan to reach (a golden), though the screen still draws what the state offers.
 * @property goals what the goal fact, the overflow and the goal picker do (slice G6b); none by default, as [loans].
 */
internal class DetailActions(
    val onBack: () -> Unit,
    val onEdit: () -> Unit,
    val onSplit: () -> Unit,
    val onVerify: () -> Unit,
    val onDelete: () -> Unit,
    val loans: DetailLoanActions = DetailLoanActions.NONE,
    val goals: DetailGoalActions = DetailGoalActions.NONE,
)

/**
 * What the loan parts of the detail do (slice F7a, plan FD13). The ids are the picker's or the fact's, still untrusted
 * text to the ViewModel, which hands them to core.
 *
 * @property onOpenLoan opens the detail of the loan a transaction is linked to (the fact's tap).
 * @property onLink links the expense to the loan the picker chose, as an EMI of it or as the purchase converted into
 *   it ([DetailLink.Loan]).
 * @property onUnlink clears the loan link.
 * @property onNewLoan opens the loan form, filled in from this purchase.
 */
internal class DetailLoanActions(
    val onOpenLoan: (String) -> Unit,
    val onLink: (DetailLink) -> Unit,
    val onUnlink: () -> Unit,
    val onNewLoan: () -> Unit,
) {
    companion object {
        /** Every action does nothing. */
        val NONE = DetailLoanActions({}, {}, {}, {})
    }
}

/**
 * What the goal parts of the detail do (slice G6b, plan GD12). The ids are the picker's or the fact's, still untrusted
 * text to the ViewModel, which hands them to core.
 *
 * @property onOpenGoal opens the detail of the goal a transaction counts towards (the fact's tap).
 * @property onLink makes the transaction count towards the goal the picker chose ([DetailLink.Goal]).
 * @property onUnlink stops it counting towards its goal.
 * @property onNewGoal opens the empty goal form.
 */
internal class DetailGoalActions(
    val onOpenGoal: (String) -> Unit,
    val onLink: (DetailLink) -> Unit,
    val onUnlink: () -> Unit,
    val onNewGoal: () -> Unit,
) {
    companion object {
        /** Every action does nothing. */
        val NONE = DetailGoalActions({}, {}, {}, {})
    }
}
