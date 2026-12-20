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
import dev.imagh.pft.app.ui.loans.LoanPick
import dev.imagh.pft.app.ui.loans.LoanPickerSheet
import dev.imagh.pft.app.ui.theme.PftSymbol

/**
 * The overflow at the end of the detail's header with the loan actions the transaction offers (slice F7a, plan
 * FD13), in the order [offered] lists them: Link to a loan, Converted to EMI (an unlinked expense) or Unlink from loan
 * (a linked one). Nothing is drawn when [offered] is empty (an income, a transfer): a control that cannot act is never
 * shown. Choosing an item closes the menu first.
 *
 * @param offered the actions the transaction offers ([TransactionDetail.loanActions]).
 * @param enabled false while an action is under way: the button dims and cannot open the menu.
 * @param onLink opens the picker to link the expense as an EMI.
 * @param onConvert opens the picker to convert the purchase.
 * @param onUnlink clears the link.
 */
@Composable
internal fun RowScope.DetailLoanMenu(
    offered: List<EntityAction>,
    enabled: Boolean,
    onLink: () -> Unit,
    onConvert: () -> Unit,
    onUnlink: () -> Unit,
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
                val (label, choose) =
                    when (action) {
                        EntityAction.LINK_LOAN -> R.string.transaction_loan_link to onLink
                        EntityAction.CONVERT -> R.string.transaction_loan_convert to onConvert
                        EntityAction.UNLINK_LOAN -> R.string.transaction_loan_unlink to onUnlink
                        else -> return@forEach
                    }
                DropdownMenuItem(
                    text = { Text(stringResource(label)) },
                    onClick = {
                        open = false
                        choose()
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
 * - A pick hands the loan's id to [DetailLoanActions.onLink] or [DetailLoanActions.onConvert], by what is being picked.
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
    val open = picking?.takeIf { it.action() in offered } ?: return
    LoanPickerSheet(
        pick = open,
        choices = choices,
        onPick = { id -> if (open == LoanPick.Link) actions.onLink(id) else actions.onConvert(id) },
        onNewLoan = {
            onPicking(null)
            actions.onNewLoan()
        },
        onDismiss = { onPicking(null) },
    )
}

/** The loan action a picker is for. */
private fun LoanPick.action(): EntityAction =
    when (this) {
        LoanPick.Link -> EntityAction.LINK_LOAN
        LoanPick.Convert -> EntityAction.CONVERT
    }
