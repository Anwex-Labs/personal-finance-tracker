package dev.imagh.pft.app.ui.transactions

import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.ui.common.failureRes
import dev.imagh.pft.app.ui.nav.SharedElements
import java.time.Clock

/**
 * The detail wired to its [TransactionDetailViewModel]: the only place that touches the ViewModel.
 * `LifecycleResumeEffect` reads again whenever the screen resumes (back from the edit form), so an edit shows on
 * return; the first resume after creation is covered by the creation read ([TransactionDetailViewModel.onResume]).
 *
 * - **Leaving.** A deleted transaction calls [TransactionDetailNavigation.onDeleted] with its id; one that does not
 *   exist (or was deleted meanwhile, or is reported missing by the edit form through [missing]) calls
 *   [TransactionDetailNavigation.onNotFound]. A delete wins if both are set, so the screen leaves once.
 * - **Failures.** An unexpected failure of Delete, Mark verified or a loan action shows its fixed message; so does a
 *   loan action core refused because the screen was stale ([TransactionDetailUiState.refusal], for example "That loan
 *   no longer exists"), then the ViewModel clears it.
 * - **Loans (F7a).** The Loan fact opens the loan and "New loan from this purchase" opens the loan form filled in from
 *   this transaction ([TransactionDetailNavigation.loans]); the picker's choices go to the ViewModel.
 *
 * @param services the open object graph the ViewModel is built over.
 * @param clock gives the clock whose zone formats the history's times.
 * @param rawId the route's id (untrusted text).
 * @param navigation where the screen can go.
 * @param missing true when the edit form found the transaction gone and left a flag on this entry.
 */
@Composable
internal fun TransactionDetailRoute(
    services: AppServices,
    clock: () -> Clock,
    rawId: String?,
    navigation: TransactionDetailNavigation,
    missing: Boolean,
    modifier: Modifier = Modifier,
) {
    val factory = remember(services, rawId) { TransactionDetailViewModel.factory(services, clock, rawId) }
    val viewModel: TransactionDetailViewModel = viewModel(factory = factory)
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleResumeEffect(viewModel) {
        viewModel.onResume()
        onPauseOrDispose {}
    }
    val latest by rememberUpdatedState(navigation)
    val snackbars = remember { SnackbarHostState() }
    val deleted = state.deleted
    // The screen leaves once: a second reason arriving while it slides away must not pop the screen underneath.
    var leaving by remember { mutableStateOf(false) }
    LaunchedEffect(deleted, state.notFound, missing) {
        if (leaving) return@LaunchedEffect
        when {
            deleted != null -> latest.onDeleted(deleted)
            state.notFound || missing -> latest.onNotFound()
            else -> return@LaunchedEffect
        }
        leaving = true
    }
    FixedMessages(state, snackbars, viewModel)
    val actions = remember(viewModel) { detailActions(viewModel) { latest } }
    TransactionDetailScreen(
        state,
        actions,
        modifier,
        snackbarHost = { SnackbarHost(snackbars) },
        sharedKey = rawId?.let(SharedElements::transaction),
    )
}

/** Shows the fixed message of a failed action or a refused loan action on [snackbars], then clears it. */
@Composable
private fun FixedMessages(
    state: TransactionDetailUiState,
    snackbars: SnackbarHostState,
    viewModel: TransactionDetailViewModel,
) {
    state.failedAction?.let { action ->
        val message = stringResource(action.failureRes())
        LaunchedEffect(action) {
            snackbars.showSnackbar(message)
            viewModel.failureShown()
        }
    }
    state.refusal?.let { refusal ->
        val message = stringResource(refusal)
        LaunchedEffect(refusal) {
            snackbars.showSnackbar(message)
            viewModel.failureShown()
        }
    }
}

/** The screen's actions over [viewModel]; [navigation] is read at tap time, so the latest one is always used. */
private fun detailActions(
    viewModel: TransactionDetailViewModel,
    navigation: () -> TransactionDetailNavigation,
): DetailActions {
    fun openWith(go: (String) -> Unit) {
        viewModel.state.value.detail
            ?.let { go(it.id) }
    }
    return DetailActions(
        onBack = { navigation().onBack() },
        onEdit = { openWith { navigation().onEdit(it) } },
        onSplit = { openWith { navigation().onSplit(it) } },
        onVerify = viewModel::verify,
        onDelete = viewModel::delete,
        loans =
            DetailLoanActions(
                onOpenLoan = { navigation().loans.onOpenLoan(it) },
                onLink = viewModel::linkToLoan,
                onConvert = viewModel::convertToEmi,
                onUnlink = viewModel::unlinkFromLoan,
                onNewLoan = { openWith { navigation().loans.onNewLoan(it) } },
            ),
    )
}
