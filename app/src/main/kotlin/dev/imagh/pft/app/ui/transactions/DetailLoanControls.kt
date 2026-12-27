package dev.imagh.pft.app.ui.transactions

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.imagh.pft.R
import dev.imagh.pft.app.log.EntityAction
import dev.imagh.pft.app.ui.common.HeaderIconButton
import dev.imagh.pft.app.ui.goals.GoalPickerSheet
import dev.imagh.pft.app.ui.loans.LoanPick
import dev.imagh.pft.app.ui.loans.LoanPickerSheet
import dev.imagh.pft.app.ui.theme.PftSymbol

/**
 * The overflow at the end of the detail's header with the link actions the transaction offers (slice F7a plan FD13,
 * slice G6b plan GD12), in the order [offered] lists them: Add to goal or Remove from goal, then Link to a loan,
 * Converted to EMI (an unlinked expense) or Unlink from loan (a linked one). Nothing is drawn when [offered] is empty:
 * a control that cannot act is never shown. Choosing an item closes the menu first. An action the menu has no words for
 * is not listed.
 *
 * @param offered the actions the transaction offers ([TransactionDetail.goalActions] and
 *   [TransactionDetail.loanActions]).
 * @param enabled false while an action is under way: the button dims and cannot open the menu.
 * @param onAction does what the chosen action means (the screen opens a picker or clears the link).
 */
@Composable
internal fun RowScope.DetailLinkMenu(
    offered: List<EntityAction>,
    enabled: Boolean,
    onAction: (EntityAction) -> Unit,
) {
    if (offered.isEmpty()) return
    Spacer(Modifier.weight(1f))
    var open by rememberSaveable { mutableStateOf(false) }
    Box {
        HeaderIconButton(
            PftSymbol.OVERFLOW,
            stringResource(R.string.transaction_detail_more_options),
            onClick = { open = true },
            enabled = enabled,
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            offered.forEach { action ->
                val label =
                    when (action) {
                        EntityAction.LINK_LOAN -> R.string.transaction_loan_link
                        EntityAction.CONVERT -> R.string.transaction_loan_convert
                        EntityAction.UNLINK_LOAN -> R.string.transaction_loan_unlink
                        EntityAction.LINK_GOAL -> R.string.transaction_goal_add
                        EntityAction.UNLINK_GOAL -> R.string.transaction_goal_remove
                        else -> return@forEach
                    }
                DropdownMenuItem(
                    text = { Text(stringResource(label)) },
                    onClick = {
                        open = false
                        onAction(action)
                    },
                )
            }
        }
    }
}

/**
 * The picker for [picking], drawn only while the transaction still offers its action (a picker for Link left open
 * over an expense that was linked meanwhile goes away instead of offering what core would refuse).
 *
 * - A pick hands [DetailLoanActions.onLink] a [DetailLink.Loan]: what is being picked and the loan's id.
 * - "New loan from this purchase" takes the picker away **at once** (so it is not restored when the user comes back
 *   from the form) and asks for the form.
 *
 * @param picking what the picker is for, or null for no picker.
 * @param offered the actions the transaction offers ([TransactionDetail.loanActions]).
 * @param choices the open loans to pick from.
 * @param actions what a pick does.
 * @param onPicking changes [picking]: null when the picker closes.
 */
@Composable
internal fun LoanPickerHost(
    picking: LoanPick?,
    offered: List<EntityAction>,
    choices: List<LoanChoice>,
    actions: DetailLoanActions,
    onPicking: (LoanPick?) -> Unit,
) {
    val open = picking?.takeIf { it.action in offered } ?: return
    LoanPickerSheet(
        pick = open,
        choices = choices,
        onPick = { id -> actions.onLink(DetailLink.Loan(open, id)) },
        onNewLoan = {
            onPicking(null)
            actions.onNewLoan()
        },
        onDismiss = { onPicking(null) },
    )
}

/**
 * The goal picker, drawn while [open] (slice G6b, plan GD12).
 *
 * - A pick hands [DetailGoalActions.onLink] a [DetailLink.Goal].
 * - "New goal" takes the picker away **at once** (so it is not restored when the user comes back from the form) and
 *   asks for the form.
 *
 * @param open true while the picker should be shown: it was asked for and the transaction still offers Add to goal.
 * @param choices the active goals to pick from.
 * @param actions what a pick does.
 * @param onClose takes the picker away.
 */
@Composable
internal fun GoalPickerHost(
    open: Boolean,
    choices: List<GoalChoice>,
    actions: DetailGoalActions,
    onClose: () -> Unit,
) {
    if (!open) return
    GoalPickerSheet(
        choices = choices,
        onPick = { id -> actions.onLink(DetailLink.Goal(id)) },
        onNewGoal = {
            onClose()
            actions.onNewGoal()
        },
        onDismiss = onClose,
    )
}
