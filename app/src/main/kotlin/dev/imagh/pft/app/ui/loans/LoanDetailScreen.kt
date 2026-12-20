package dev.imagh.pft.app.ui.loans

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.imagh.pft.R
import dev.imagh.pft.app.ui.common.BottomActionBar
import dev.imagh.pft.app.ui.common.BottomBarAction
import dev.imagh.pft.app.ui.common.CollapsingHeaderScaffold
import dev.imagh.pft.app.ui.common.HeaderIconButton
import dev.imagh.pft.app.ui.common.HeaderStyle
import dev.imagh.pft.app.ui.common.MoneySize
import dev.imagh.pft.app.ui.common.MoneyText
import dev.imagh.pft.app.ui.recurring.ConfirmOccurrenceSheet
import dev.imagh.pft.app.ui.theme.PftSymbol

/**
 * One loan, drawn from [state] alone (slice F6c, plan FD13).
 *
 * - **Header.** A dashboard header on the plain canvas: the loan's display name, "HDFC Bank ··1234" under it and the
 *   EMI as the hero with "a month" as its caption. Back at the start and, for a loan that was found, an overflow at
 *   the end with **Close loan** (an open loan) or **Reopen loan** (a closed one) and **Delete loan**. Delete asks
 *   nothing: it is undone by the Undo the Loans list offers.
 * - **Body.** The status in words ("Closed", or "All paid" while every EMI is paid), the meter with the progress line
 *   ("38 of 240 EMIs paid · ₹50,50,000.00 left · last EMI Dec 2042") and the EMIs paid before tracking; then the
 *   **Next EMI** with Confirm early and Skip (through the confirm sheet), or **Set up EMI schedule** when the loan
 *   has none; for an all-paid loan a **Close loan** row (nothing closes it by itself); the facts; the **EMIs** (the
 *   newest, then "and 12 earlier") and the **Converted purchase**, which open the transaction; last the **History**
 *   (what happened to the loan, newest first, from the audit trail: the shared history block, as the budget and the
 *   rule details draw theirs; none draws no section).
 * - **Actions.** The bottom bar has Edit. Every button is off while an action is in flight. The confirm sheet is the
 *   Recurring screens' shared one.
 *
 * Nothing is drawn but the header until [LoanDetailUiState.loaded] and the loan was found. It holds no ViewModel, so
 * tests and goldens draw it from fake data; [LoanDetailRoute] wires the real one.
 *
 * @param state what to show.
 * @param actions what the buttons, the rows and the sheet do.
 * @param snackbars the state behind the host this screen renders.
 * @param sheetFailure a fixed failure message to show inside the open confirm sheet, or null.
 */
@Composable
internal fun LoanDetailScreen(
    state: LoanDetailUiState,
    actions: LoanDetailActions,
    snackbars: SnackbarHostState,
    modifier: Modifier = Modifier,
    sheetFailure: String? = null,
) {
    val texts = rememberLoanTexts()
    val words = rememberLoanDetailWords()
    val read = state.read
    val model = remember(read, texts, words) { read?.let { LoanDetailMapper.model(it, texts, words) } }
    CollapsingHeaderScaffold(
        title = model?.title ?: stringResource(R.string.loan_detail_title),
        modifier = modifier,
        style = HeaderStyle.Dashboard,
        subtitle = model?.subtitle,
        hero = model?.let { { MoneyText(it.amount.amount, it.amount.semantic, size = MoneySize.Hero) } },
        heroCaption = model?.amount?.caption,
        actions = { HeaderActions(model?.menu, state.working, actions) },
        bottomBar = model?.let { { EditBar(state.working) { actions.onEdit(false) } } },
        snackbarHost = { SnackbarHost(snackbars) },
    ) {
        if (model != null && read != null) loanDetailBody(model, read, state.zone, state.working, actions)
    }
    state.sheet?.let { ConfirmOccurrenceSheet(it, state.today, actions.sheet, failure = sheetFailure) }
}

/** Back at the start, and for a loan that was found the overflow with Close or Reopen, and Delete, at the end. */
@Composable
private fun RowScope.HeaderActions(
    menu: LoanMenu?,
    working: Boolean,
    actions: LoanDetailActions,
) {
    HeaderIconButton(PftSymbol.BACK, stringResource(R.string.form_back), actions.onBack)
    if (menu == null) return
    Spacer(Modifier.weight(1f))
    var menuOpen by rememberSaveable { mutableStateOf(false) }
    Box {
        HeaderIconButton(
            PftSymbol.OVERFLOW,
            stringResource(R.string.loan_detail_more_options),
            onClick = { menuOpen = true },
            enabled = !working,
        )
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            if (menu.canClose) MenuItem(R.string.loan_action_close, LoanAction.Close, actions) { menuOpen = false }
            if (menu.canReopen) MenuItem(R.string.loan_action_reopen, LoanAction.Reopen, actions) { menuOpen = false }
            MenuItem(R.string.loan_action_delete, LoanAction.Delete, actions) { menuOpen = false }
        }
    }
}

/** One entry of the overflow: [label], then it closes the menu and does [action]. */
@Composable
private fun MenuItem(
    label: Int,
    action: LoanAction,
    actions: LoanDetailActions,
    closeMenu: () -> Unit,
) {
    DropdownMenuItem(
        text = { Text(stringResource(label)) },
        onClick = {
            closeMenu()
            actions.onAction(action)
        },
    )
}

/** Edit as the one action of the bottom bar; it is off while an action is in flight. */
@Composable
private fun EditBar(
    working: Boolean,
    onEdit: () -> Unit,
) {
    BottomActionBar(BottomBarAction(stringResource(R.string.entity_action_edit), !working, onEdit))
}
