package dev.imagh.pft.app.ui.recurring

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
import java.time.Clock

/**
 * The rule detail wired to its [RecurringDetailViewModel]: the only place that touches the ViewModel.
 *
 * - **Reload on resume.** `LifecycleResumeEffect` calls [RecurringDetailViewModel.onResume], which reads again
 *   whenever the screen resumes except the first time (the read made on creation covers it), so an edit made in the
 *   form shows on return.
 * - **Failures** show a fixed "Couldn't ... Try again." message and are then cleared: in a snackbar, or, while the
 *   confirm sheet is open, inside the sheet (see [rememberSheetFailure]).
 * - **Leaving.** A rule that does not exist pops back with [RecurringDetailNavigation.notFound]; one deleted from
 *   here pops back with [RecurringDetailNavigation.deleted], and the list offers Undo. Each is reported once.
 *
 * @param services the open object graph the ViewModel is built over.
 * @param clock gives the clock for each read: its instant is "now" and its zone is the user's.
 * @param ruleId the rule's id as it arrived in the route: untrusted text, judged by the ViewModel.
 * @param navigation where the screen goes.
 */
@Composable
internal fun RecurringDetailRoute(
    services: AppServices,
    clock: () -> Clock,
    ruleId: String?,
    navigation: RecurringDetailNavigation,
    modifier: Modifier = Modifier,
) {
    val factory = remember(services, ruleId) { RecurringDetailViewModel.factory(services, clock, ruleId) }
    val viewModel: RecurringDetailViewModel = viewModel(factory = factory)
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
            DetailOutcome.NotFound -> latest.notFound()
            is DetailOutcome.Deleted -> latest.deleted(outcome.ruleId)
        }
    }
    val sheetFailure = rememberSheetFailure(state.failedAction, state.sheet, snackbars, viewModel::failureShown)

    val rule = state.read?.detail?.rule
    val actions =
        remember(viewModel, rule) {
            RecurringDetailActions(
                onBack = { latest.back() },
                onEdit = { rule?.let { latest.openEditor(it) } },
                onOpenTransaction = { latest.openTransaction(it) },
                onOpenSheet = viewModel::openSheet,
                onAction = viewModel::onAction,
                sheet = sheetActions(viewModel) { latest },
            )
        }
    Box(modifier.fillMaxSize()) { RecurringDetailScreen(state, actions, snackbars, sheetFailure = sheetFailure) }
}

/**
 * What the confirm sheet does on the detail: its fields, Confirm and Skip go to the ViewModel's driver, and a blocked
 * date's "Edit rule" closes the sheet and opens the form. The detail opens the sheet by date
 * ([RecurringDetailActions.onOpenSheet]), so the "open a waiting date" action the shared set asks for does nothing.
 */
private fun sheetActions(
    viewModel: RecurringDetailViewModel,
    navigation: () -> RecurringDetailNavigation,
): RecurringActions {
    val driver = viewModel.sheetDriver
    return RecurringActions(
        openDue = {},
        changeSheet = driver::change,
        dismissSheet = driver::dismiss,
        confirm = driver::confirm,
        skip = driver::skip,
        editRule = {
            driver.dismiss()
            viewModel.state.value.read
                ?.detail
                ?.rule
                ?.let { navigation().openEditor(it) }
        },
    )
}
