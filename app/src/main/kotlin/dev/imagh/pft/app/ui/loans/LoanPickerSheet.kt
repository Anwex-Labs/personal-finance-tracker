package dev.imagh.pft.app.ui.loans

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import dev.imagh.pft.R
import dev.imagh.pft.app.ui.common.EmptyState
import dev.imagh.pft.app.ui.common.GroupedSectionDefaults
import dev.imagh.pft.app.ui.common.PftBottomSheet
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.transactions.LoanChoice

/**
 * The sheet that asks "which loan?" on a transaction's detail (slice F7a, plan FD13). It is built on [PftBottomSheet]
 * and holds no state of its own beyond "already answered": it draws the [choices] it is given, in the order given
 * (core's: name ignoring case), and reports what happened. **Business rules are not here**: which loans are open, and
 * whether the link is allowed, are the ViewModel's and core's.
 *
 * - **Rows.** Each loan is one button row with its name. Nothing is selected (there is no current choice), so the rows
 *   are plain buttons, not a radio group.
 * - **[LoanPick.Convert]** ends with **New loan from this purchase**, which asks the caller to open the loan form
 *   filled in from the purchase. [LoanPick.Link] never offers it.
 * - **Empty.** With no open loans the sheet says "No open loans"; Convert still offers the new loan row.
 * - **Picking.** One tap, on a loan or on the new loan row, calls [onPick] or [onNewLoan] once and slides the sheet
 *   out, then [onDismiss]; taps while it slides out are ignored, so a double tap cannot pick two loans.
 * - **Dismissing without picking** (Back, the scrim, a swipe down) calls [onDismiss] only.
 *
 * The consumer shows it with `if (open) LoanPickerSheet(...)` and closes it in [onDismiss]. It logs nothing: a loan's
 * name is never logged.
 *
 * @param pick which action the sheet is for.
 * @param choices the open loans to offer.
 * @param onPick called with the tapped loan's id.
 * @param onNewLoan called when "New loan from this purchase" is tapped.
 * @param onDismiss called once when the sheet has closed, whether or not something was picked.
 */
@Composable
internal fun LoanPickerSheet(
    pick: LoanPick,
    choices: List<LoanChoice>,
    onPick: (String) -> Unit,
    onNewLoan: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val convert = pick == LoanPick.Convert
    val title = stringResource(if (convert) R.string.transaction_loan_convert else R.string.transaction_loan_link)
    PftBottomSheet(title = title, onDismiss = onDismiss, modifier = modifier) { close ->
        var answered by remember { mutableStateOf(false) }
        // The first tap wins: the sheet takes a moment to slide out and a second tap must not pick again.
        val once: (() -> Unit) -> () -> Unit = { action ->
            {
                if (!answered) {
                    answered = true
                    action()
                    close()
                }
            }
        }
        LazyColumn {
            if (choices.isEmpty()) {
                item(key = "empty") { EmptyState(stringResource(R.string.loan_picker_empty)) }
            } else {
                item(key = "prompt") { Prompt(convert) }
                items(choices, key = { it.id }) { loan -> LoanRow(loan.name, once { onPick(loan.id) }) }
            }
            if (convert) item(key = "new") { NewLoanRow(once(onNewLoan)) }
        }
    }
}

/** The question over the loans, in the quieter text style. */
@Composable
private fun Prompt(convert: Boolean) {
    val words = if (convert) R.string.loan_picker_convert_prompt else R.string.loan_picker_link_prompt
    Text(
        stringResource(words),
        Modifier.padding(horizontal = PftTheme.spacing.gutter, vertical = PftTheme.spacing.sm),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
    )
}

/** One open loan: its name, a button at least as tall as a list item (56dp). */
@Composable
private fun LoanRow(
    name: String,
    onClick: () -> Unit,
) {
    ListItem(
        headlineContent = { Text(name) },
        modifier = Modifier.clickable(role = Role.Button, onClick = onClick),
        colors = GroupedSectionDefaults.listItemColors(),
    )
}

/** "New loan from this purchase", in the accent colour, with what it does under it. */
@Composable
private fun NewLoanRow(onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(stringResource(R.string.loan_picker_new), color = MaterialTheme.colorScheme.primary) },
        modifier = Modifier.clickable(role = Role.Button, onClick = onClick),
        supportingContent = { Text(stringResource(R.string.loan_picker_new_detail)) },
        colors = GroupedSectionDefaults.listItemColors(),
    )
}
