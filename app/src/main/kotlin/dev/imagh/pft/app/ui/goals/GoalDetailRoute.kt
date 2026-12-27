package dev.imagh.pft.app.ui.goals

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import dev.imagh.pft.app.ui.recurring.rememberSheetFailure
import dev.imagh.pft.app.ui.transactions.DeletedTransactionUndo
import dev.imagh.pft.app.ui.transactions.Returned
import java.time.Clock

/**
 * The goal detail wired to its [GoalDetailViewModel]: the only place that touches the ViewModel.
 *
 * - **Reload on resume.** `LifecycleResumeEffect` calls [GoalDetailViewModel.onResume], which reads again whenever
 *   the screen resumes except the first time (the read made on creation covers it), so an edit made in the form, or
 *   a contribution changed from its detail, shows on return.
 * - **Undo.** A contribution deleted from its own detail returns here with its id in [returned]; the screen offers
 *   "Undo" ([DeletedTransactionUndo]), and Undo restores it through the ViewModel. The id is untrusted text and is
 *   never logged. A transaction that no longer exists shows "That transaction no longer exists".
 * - **Failures** show a fixed "Couldn't ... Try again." message in the snackbar and are then cleared.
 * - **Leaving.** A goal that does not exist pops back with [GoalDetailNavigation.notFound]; one deleted from here
 *   pops back with [GoalDetailNavigation.deleted], and the Goals list offers Undo. Each is reported once.
 *
 * @param services the open object graph the ViewModel is built over.
 * @param clock gives the clock for each read: its instant is "now" and its zone is the user's.
 * @param goalId the goal's id as it arrived in the route: untrusted text, judged by the ViewModel.
 * @param navigation where the screen goes.
 * @param returned what the transaction detail left for this screen: a not-found message and a delete to offer Undo for.
 */
@Composable
internal fun GoalDetailRoute(
    services: AppServices,
    clock: () -> Clock,
    goalId: String?,
    navigation: GoalDetailNavigation,
    returned: Returned,
    modifier: Modifier = Modifier,
) {
    val factory = remember(services, goalId) { GoalDetailViewModel.factory(services, clock, goalId) }
    val viewModel: GoalDetailViewModel = viewModel(factory = factory)
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbars = remember { SnackbarHostState() }
    val latest by rememberUpdatedState(navigation)

    LifecycleResumeEffect(viewModel) {
        viewModel.onResume()
        onPauseOrDispose {}
    }
    LaunchedEffect(state.outcome) {
        when (val outcome = state.outcome) {
            null -> Unit
            GoalDetailOutcome.NotFound -> latest.notFound()
            is GoalDetailOutcome.Deleted -> latest.deleted(outcome.goalId)
        }
    }
    // The detail opens no sheet, so a failure is always said in the snackbar.
    rememberSheetFailure(state.failedAction, null, snackbars, viewModel::failureShown)
    TransactionMessages(state, viewModel, returned, snackbars)

    val id =
        state.read
            ?.detail
            ?.goal
            ?.meta
            ?.id
    val actions =
        remember(viewModel, id) {
            GoalDetailActions(
                onBack = { latest.back() },
                onEdit = { id?.let { latest.edit(it) } },
                onOpenTransaction = { latest.openTransaction(it) },
                onAction = viewModel::onAction,
            )
        }
    Box(modifier.fillMaxSize()) { GoalDetailScreen(state, actions, snackbars) }
}

/** What the transaction detail left behind: a transaction that no longer exists, and the Undo of a delete. */
@Composable
private fun TransactionMessages(
    state: GoalDetailUiState,
    viewModel: GoalDetailViewModel,
    returned: Returned,
    snackbars: SnackbarHostState,
) {
    val goneText = stringResource(R.string.transactions_not_found)
    LaunchedEffect(returned.notFound) {
        if (returned.notFound) {
            snackbars.showSnackbar(goneText)
            returned.onNotFoundShown()
        }
    }
    DeletedTransactionUndo(
        returned = returned,
        notice = state.notice,
        host = snackbars,
        onUndo = viewModel::restore,
        onNoticeShown = viewModel::noticeShown,
    )
}
