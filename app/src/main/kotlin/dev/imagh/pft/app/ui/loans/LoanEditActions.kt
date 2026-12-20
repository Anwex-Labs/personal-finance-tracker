package dev.imagh.pft.app.ui.loans

/**
 * What the loan form can do; [LoanEditRoute] wires these to the ViewModel.
 *
 * @property onChange applies one edit of a field (see [LoanEditChange]).
 * @property save Save was tapped.
 */
internal class LoanEditActions(
    val onChange: (LoanEditChange) -> Unit,
    val save: () -> Unit,
)

/**
 * Where the loan form can go; the route wires these to the navigation host.
 *
 * @property done called once when the loan is saved.
 * @property notFound called once when the loan asked for does not exist (or vanished while the form was open).
 * @property back called when Back is tapped.
 */
internal class LoanEditNavigation(
    val done: () -> Unit,
    val notFound: () -> Unit,
    val back: () -> Unit,
)
