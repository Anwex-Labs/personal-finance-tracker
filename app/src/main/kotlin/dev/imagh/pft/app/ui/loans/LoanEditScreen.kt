package dev.imagh.pft.app.ui.loans

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.imagh.pft.R
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.ui.common.AccountPicker
import dev.imagh.pft.app.ui.common.EditFormScaffold
import dev.imagh.pft.app.ui.common.ProblemLine
import java.time.Clock

/**
 * The loan create and edit form drawn from [state] alone, on the shared `EditFormScaffold`, with Save in the bottom
 * bar and Back in the header (slice F6b, plan FD13).
 *
 * - **Creating** shows every field: lender, name, EMI amount, first EMI on, tenure, EMIs already paid, amount
 *   borrowed, interest rate and the loan account's last four digits, then the EMI schedule: "Track upcoming EMIs"
 *   (on), "Pays from", "When due" ("Ask me first" by default) and a live preview of the first EMI to track and of the
 *   EMIs already due.
 * - **Editing** shows the first EMI date and the EMIs already paid as read-only facts, because they are fixed once the
 *   loan exists (plan §12 Q4); everything else stays editable. A loan with an EMI schedule shows its section (its
 *   account and mode editable, the switch on and fixed); a loan with none shows no section.
 * - **Schedule mode** ([LoanEditUiState.scheduleMode], from the loan detail's "Set up EMI schedule") titles the form
 *   "Schedule EMIs" (not "Set up EMI schedule", which the title cuts off, nor "EMI schedule", the section's own
 *   heading), shows the loan as read-only facts ([loanFacts]) and the schedule section; in place of its preview it
 *   says so when the first EMI to track is too long ago to schedule.
 * - **A purchase being converted** (F7a) that core refused (it was linked, or turned into an income, since the form
 *   opened) shows its fixed message ([LoanEditUiState.purchaseRefusal]) as a polite live region, like a failed save.
 * - **Each field shows its own error** from [state]. **Nothing is drawn before the form has loaded** or once the loan
 *   was not found, and Save is disabled in both and while saving. After an unexpected failure a fixed "Couldn't save.
 *   Try again." line appears as a polite live region.
 *
 * It holds no ViewModel, so tests and goldens render it from fake data; [LoanEditRoute] wires the real one.
 *
 * @param state what to show.
 * @param actions what each field and Save do.
 * @param onBack called when Back is tapped.
 */
@Composable
internal fun LoanEditScreen(
    state: LoanEditUiState,
    actions: LoanEditActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var accountSheet by rememberSaveable { mutableStateOf(false) }
    val title =
        when {
            state.scheduleMode -> R.string.loan_schedule_title
            state.editing -> R.string.loan_form_edit_title
            else -> R.string.loan_form_new_title
        }
    EditFormScaffold(
        title = stringResource(title),
        onPrimary = actions.save,
        modifier = modifier,
        saving = state.saving || !state.loaded || state.notFound,
        onBack = onBack,
    ) {
        if (!state.loaded || state.notFound) return@EditFormScaffold
        if (state.scheduleMode) loanFacts(state) else loanFields(state, actions)
        if (state.scheduleShown) scheduleFields(state, actions) { accountSheet = true }
        if (state.saveFailed) item { ProblemLine(stringResource(R.string.form_save_failed)) }
        state.purchaseRefusal?.let { message -> item { ProblemLine(stringResource(message)) } }
    }
    if (accountSheet) {
        AccountPicker(
            state.accounts,
            state.accountId,
            { actions.onChange(LoanEditChange.PaysFrom(it)) },
            { accountSheet = false },
        )
    }
}

/**
 * The loan form wired to its [LoanEditViewModel]: the only place that touches the ViewModel. When the loan is saved
 * it calls [LoanEditNavigation.done] once; when the loan asked for does not exist it calls
 * [LoanEditNavigation.notFound] once. The caller navigates away in both cases.
 *
 * @param services the open object graph the services are taken from.
 * @param clock gives the clock for "today" and the zone.
 * @param loanId the loan to edit as it arrived in the route (untrusted text), or null to create.
 * @param scheduleMode open [loanId] only to give it an EMI schedule (the route's `schedule=1`).
 * @param convert the route's `convert=<transactionId>` (untrusted text), to prefill a new loan from that purchase.
 * @param navigation where saving, a missing loan and Back go.
 */
@Composable
internal fun LoanEditRoute(
    services: AppServices,
    clock: () -> Clock,
    loanId: String?,
    navigation: LoanEditNavigation,
    modifier: Modifier = Modifier,
    scheduleMode: Boolean = false,
    convert: String? = null,
) {
    val factory =
        remember(services, loanId, scheduleMode, convert) {
            LoanEditViewModel.factory(services, clock, loanId, scheduleMode, convert)
        }
    val viewModel: LoanEditViewModel = viewModel(factory = factory)
    val state by viewModel.state.collectAsStateWithLifecycle()
    val latestNavigation by rememberUpdatedState(navigation)
    LaunchedEffect(state.saved) { if (state.saved) latestNavigation.done() }
    LaunchedEffect(state.notFound) { if (state.notFound) latestNavigation.notFound() }
    val actions = remember(viewModel) { LoanEditActions(onChange = viewModel::onChange, save = viewModel::submit) }
    LoanEditScreen(state, actions, onBack = { latestNavigation.back() }, modifier = modifier)
}
