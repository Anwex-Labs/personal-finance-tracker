package dev.imagh.pft.app.ui.goals

import dev.imagh.pft.ledger.ids.GoalId

/**
 * What the goal detail's buttons and rows can do; [GoalDetailRoute] wires these to the ViewModel and to navigation.
 *
 * @property onBack leaves the screen: the header's Back arrow.
 * @property onEdit opens the goal's form: the bottom bar's Edit.
 * @property onOpenTransaction opens the detail of a contribution, by the id its row opens with (a transfer: its
 *   outgoing leg's).
 * @property onAction archives, unarchives or deletes the goal: the header's overflow.
 */
internal class GoalDetailActions(
    val onBack: () -> Unit,
    val onEdit: () -> Unit,
    val onOpenTransaction: (String) -> Unit,
    val onAction: (GoalAction) -> Unit,
)

/**
 * Where the goal detail can go; the route wires these to the navigation host.
 *
 * @property back pops to where the detail was opened from.
 * @property edit opens the goal form for a goal.
 * @property openTransaction opens a transaction's detail.
 * @property notFound pops back because the goal does not exist (unknown, deleted, or a malformed id): the Goals list
 *   says so.
 * @property deleted pops back because the goal was deleted from here: the Goals list offers Undo.
 */
internal class GoalDetailNavigation(
    val back: () -> Unit,
    val edit: (GoalId) -> Unit,
    val openTransaction: (String) -> Unit,
    val notFound: () -> Unit,
    val deleted: (GoalId) -> Unit,
)
