package dev.imagh.pft.app.ui.loans

import dev.imagh.pft.ledger.ids.LoanId

/**
 * What the Loans list can do; [LoansRoute] wires these to navigation.
 *
 * @property add opens the loan form: the add button (and the empty state's), or null to draw neither. Null until the
 *   form exists (a control that does nothing is never drawn).
 * @property open opens a loan's detail when its row is tapped, or null for rows that are not tappable (the detail
 *   does not exist yet).
 * @property back leaves the screen: the header's Back arrow, or null to draw none.
 */
internal class LoansActions(
    val add: (() -> Unit)? = null,
    val open: ((LoanId) -> Unit)? = null,
    val back: (() -> Unit)? = null,
)
