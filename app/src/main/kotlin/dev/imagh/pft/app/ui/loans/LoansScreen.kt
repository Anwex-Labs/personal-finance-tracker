package dev.imagh.pft.app.ui.loans

import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.imagh.pft.R
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.ui.common.EntityListScreen
import dev.imagh.pft.app.ui.common.RowAction
import dev.imagh.pft.app.ui.recurring.rememberSheetFailure
import dev.imagh.pft.app.ui.transactions.Returned
import dev.imagh.pft.app.ui.transactions.ReturnedMessages
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.loan.LoanSummary

/**
 * The Loans list, drawn from [state] alone (slice F6a, plan FD13): the shared `EntityListScreen` over rows from
 * [LoanRowMapper], a pushed screen with a Back arrow (it is not a tab). From the top:
 *
 * - The **open loans** (an "All paid" loan stays here until the user closes it), each with its EMI and paid count, a
 *   meter and what is left to pay when the tenure is known.
 * - **Closed (n)**: the second section, collapsed until its header is tapped, each row with a "Closed" pill.
 *
 * The subtitle counts the open loans ("3 open"; "None yet" with no loans at all). The add button (and the empty
 * state's) shows when [LoansActions.add] is set; a row is tappable when [LoansActions.open] is set. Nothing is
 * listed, and "No loans yet" is not said, until [LoansUiState.loaded].
 *
 * @param state what to show.
 * @param actions what the rows and the buttons do.
 * @param snackbars the state behind the host this screen renders, or null for a screen that shows no snackbar.
 */
@Composable
internal fun LoansScreen(
    state: LoansUiState,
    actions: LoansActions,
    modifier: Modifier = Modifier,
    snackbars: SnackbarHostState? = null,
) {
    val texts = rememberLoanTexts()
    val addLabel = stringResource(R.string.loans_add)
    val open = actions.open

    fun onClick(summary: LoanSummary): (() -> Unit)? = open?.let { { it(summary.loan.meta.id) } }

    EntityListScreen(
        title = stringResource(R.string.loans_title),
        active = state.lists.open.map { LoanRowMapper.openRow(it, texts, onClick(it)) },
        archived = state.lists.closed.map { LoanRowMapper.closedRow(it, texts, onClick(it)) },
        emptyMessage = stringResource(R.string.loans_empty),
        onBack = actions.back,
        modifier = modifier,
        add = actions.add?.let { RowAction(addLabel, it) },
        snackbarHost = { snackbars?.let { SnackbarHost(it) } },
        loaded = state.loaded,
        subtitle = if (state.loaded) LoanRowMapper.subtitle(state.lists, texts) else null,
        archivedLabel = R.string.loans_closed_header,
        emptyDetail = stringResource(R.string.loans_empty_detail),
    )
}

/**
 * The Loans list wired to its [LoansViewModel]: the only place that touches the ViewModel. `LifecycleResumeEffect`
 * calls [LoansViewModel.onResume], which reads again whenever the screen resumes except the first time (the read
 * made on creation covers it), so a change made on another screen shows up on return.
 *
 * It also says what the loan detail left for it ([Returned]): "That loan no longer exists", and "Loan deleted" with
 * **Undo**, which restores the loan with its schedule ([LoansViewModel.restore]). A failed Undo shows its fixed
 * "Couldn't restore it. Try again." message.
 *
 * @param services the open object graph the loan overview is taken from.
 * @param back pops to where the list was opened from (More).
 * @param add opens the loan form, or null while there is none (no add button is drawn).
 * @param open opens a loan's detail, or null while there is none (rows are not tappable).
 * @param returned what the loan detail left for this screen: a not-found message and a delete to offer Undo for.
 */
@Composable
internal fun LoansRoute(
    services: AppServices,
    back: () -> Unit,
    add: (() -> Unit)?,
    open: ((LoanId) -> Unit)?,
    returned: Returned,
    modifier: Modifier = Modifier,
) {
    val factory = remember(services) { LoansViewModel.factory(services) }
    val viewModel: LoansViewModel = viewModel(factory = factory)
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbars = remember { SnackbarHostState() }

    LifecycleResumeEffect(viewModel) {
        viewModel.onResume()
        onPauseOrDispose {}
    }

    // The list opens no sheet, so a failed Undo is always said in the snackbar.
    rememberSheetFailure(state.failedAction, null, snackbars, viewModel::failureShown)
    ReturnedMessages(
        returned,
        snackbars,
        stringResource(R.string.loans_not_found),
        stringResource(R.string.loans_deleted),
        viewModel::restore,
    )

    val latestBack by rememberUpdatedState(back)
    val latestAdd by rememberUpdatedState(add)
    val latestOpen by rememberUpdatedState(open)
    val actions =
        LoansActions(
            add = latestAdd?.let { { it() } },
            open = latestOpen?.let { { id -> it(id) } },
            back = { latestBack() },
        )
    LoansScreen(state, actions, modifier, snackbars)
}
