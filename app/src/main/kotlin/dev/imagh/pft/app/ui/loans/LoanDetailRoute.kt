package dev.imagh.pft.app.ui.loans

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.ui.recurring.RecurringActions
import dev.imagh.pft.app.ui.recurring.rememberSheetFailure
import java.time.Clock

/**
 * The loan detail wired to its [LoanDetailViewModel]: the only place that touches the ViewModel.
 *
 * - **Reload on resume.** `LifecycleResumeEffect` calls [LoanDetailViewModel.onResume], which reads again whenever
 *   the screen resumes except the first time (the read made on creation covers it), so a change made in the form
 *   (an edit, or a schedule just set up) shows on return.
 * - **Failures** show a fixed "Couldn't ... Try again." message and are then cleared: in a snackbar, or, while the
 *   confirm sheet is open, inside the sheet (see `rememberSheetFailure`).
 * - **Leaving.** A loan that does not exist pops back with [LoanDetailNavigation.notFound]; one deleted from here
 *   pops back with [LoanDetailNavigation.deleted], and the Loans list offers Undo. Each is reported once.
 *
 * @param services the open object graph the ViewModel is built over.
 * @param clock gives the clock for each read: its instant is "now" and its zone is the user's.
 * @param loanId the loan's id as it arrived in the route: untrusted text, judged by the ViewModel.
 * @param navigation where the screen goes.
 */
@Composable
internal fun LoanDetailRoute(
    services: AppServices,
    clock: () -> Clock,
    loanId: String?,
    navigation: LoanDetailNavigation,
    modifier: Modifier = Modifier,
) {
    val factory = remember(services, loanId) { LoanDetailViewModel.factory(services, clock, loanId) }
    val viewModel: LoanDetailViewModel = viewModel(factory = factory)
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
            LoanDetailOutcome.NotFound -> latest.notFound()
            is LoanDetailOutcome.Deleted -> latest.deleted(outcome.loanId)
        }
    }
    val sheetFailure = rememberSheetFailure(state.failedAction, state.sheet, snackbars, viewModel::failureShown)

    val id =
        state.read
            ?.detail
            ?.loan
            ?.meta
            ?.id
    val actions =
        remember(viewModel, id) {
            val driver = viewModel.sheetDriver
            LoanDetailActions(
                onBack = { latest.back() },
                onEdit = { scheduleOnly ->
                    id?.let { if (scheduleOnly) latest.setUpSchedule(it) else latest.edit(it) }
                },
                onOpenTransaction = { latest.openTransaction(it) },
                onOpenSheet = viewModel::openSheet,
                onAction = viewModel::onAction,
                // The detail opens the sheet by date (above), so the "open a waiting date" action does nothing here.
                sheet =
                    RecurringActions(
                        openDue = {},
                        changeSheet = driver::change,
                        dismissSheet = driver::dismiss,
                        confirm = driver::confirm,
                        skip = driver::skip,
                    ),
            )
        }
    Box(modifier.fillMaxSize()) { LoanDetailScreen(state, actions, snackbars, sheetFailure = sheetFailure) }
}
