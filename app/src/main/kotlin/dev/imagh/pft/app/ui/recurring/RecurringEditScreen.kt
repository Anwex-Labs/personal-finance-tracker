package dev.imagh.pft.app.ui.recurring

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
import dev.imagh.pft.app.ui.common.CategoryPicker
import dev.imagh.pft.app.ui.common.EditFormScaffold
import dev.imagh.pft.app.ui.common.ProblemLine
import dev.imagh.pft.app.ui.common.TagPicker
import dev.imagh.pft.ledger.transaction.TransactionType
import java.time.Clock

/**
 * The recurring rule create and edit form drawn from [state] alone, on the shared `EditFormScaffold`, with Save in the
 * bottom bar and Back in the header (plan ED17).
 *
 * - **Creating** shows every field: the kind (Repeating or Subscription) and, for a repeating rule, the type; the
 *   name (the provider of a subscription); the amount; the account, a transfer's destination and the category (not
 *   for a transfer); tags; how often ("Every" and its unit) and the first due date; how it ends (never, on a date or
 *   after a number of times, one at a time); when due ("Ask me first" or "Add automatically"); and a live preview of
 *   the next date and of any dates already due.
 * - **Editing** shows the kind, type, repeats and first due date as read-only facts, because they are fixed once the
 *   rule exists (plan §12 Q1); everything else stays editable, and the preview shows only the next date.
 * - **Each field shows its own error** from [state]. **Nothing is drawn before the form has loaded** or once the rule
 *   was not found, and Save is disabled in both and while saving. After an unexpected failure a fixed "Couldn't save.
 *   Try again." line appears as a polite live region.
 *
 * It holds no ViewModel, so tests and goldens render it from fake data; [RecurringEditRoute] wires the real one.
 *
 * @param state what to show.
 * @param actions what each field and Save do.
 * @param onBack called when Back is tapped.
 */
@Composable
internal fun RecurringEditScreen(
    state: RecurringEditUiState,
    actions: RecurringEditActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var sheet by rememberSaveable { mutableStateOf(RecurringSheet.NONE) }
    val title = if (state.editing) R.string.recurring_form_edit_title else R.string.recurring_form_new_title
    EditFormScaffold(
        title = stringResource(title),
        onPrimary = actions.save,
        modifier = modifier,
        saving = state.saving || !state.loaded || state.notFound,
        onBack = onBack,
    ) {
        if (!state.loaded || state.notFound) return@EditFormScaffold
        if (state.editing) factFields(state) else kindFields(state, actions)
        ruleFields(state, actions) { sheet = it }
        if (!state.editing) repeatFields(state, actions) { sheet = RecurringSheet.UNIT }
        endsFields(state, actions) { sheet = RecurringSheet.ENDS }
        modeFields(state, actions)
        previewLines(state)
        if (state.saveFailed) item { ProblemLine(stringResource(R.string.form_save_failed)) }
    }
    Sheets(state, actions, sheet) { sheet = RecurringSheet.NONE }
}

/** The open sheet, if any. */
@Composable
private fun Sheets(
    state: RecurringEditUiState,
    actions: RecurringEditActions,
    sheet: RecurringSheet,
    close: () -> Unit,
) {
    val choices = state.choices
    when (sheet) {
        RecurringSheet.NONE -> Unit
        RecurringSheet.ACCOUNT ->
            AccountPicker(
                choices.accounts,
                state.accountId,
                { actions.onChange(RecurringEditChange.Account(it)) },
                close,
            )
        RecurringSheet.TO_ACCOUNT ->
            AccountPicker(
                choices.accounts,
                state.toAccountId,
                { actions.onChange(RecurringEditChange.ToAccount(it)) },
                close,
            )
        RecurringSheet.CATEGORY ->
            CategoryPicker(
                if (state.type == TransactionType.INCOME) choices.incomeCategories else choices.expenseCategories,
                state.categoryId,
                { actions.onChange(RecurringEditChange.Category(it)) },
                close,
            )
        RecurringSheet.TAGS ->
            TagPicker(choices.tags, state.tagIds, { actions.onChange(RecurringEditChange.Tags(it)) }, close)
        RecurringSheet.UNIT ->
            UnitSheet(
                state.frequency,
                state.every.text
                    .trim()
                    .toIntOrNull() ?: 2,
                { actions.onChange(RecurringEditChange.EveryUnit(it)) },
                close,
            )
        RecurringSheet.ENDS -> EndsSheet(state.ends, { actions.onChange(RecurringEditChange.Ends(it)) }, close)
    }
}

/**
 * The recurring form wired to its [RecurringEditViewModel]: the only place that touches the ViewModel. When the rule
 * is saved it calls [RecurringEditNavigation.done] once; when the rule asked for does not exist it calls
 * [RecurringEditNavigation.notFound] once. The caller navigates away in both cases.
 *
 * @param services the open object graph the services are taken from.
 * @param clock gives the clock for "today" and the zone.
 * @param ruleId the rule to edit as it arrived in the route (untrusted text), or null to create.
 * @param navigation where saving, a missing rule and Back go.
 */
@Composable
internal fun RecurringEditRoute(
    services: AppServices,
    clock: () -> Clock,
    ruleId: String?,
    navigation: RecurringEditNavigation,
    modifier: Modifier = Modifier,
) {
    val factory = remember(services, ruleId) { RecurringEditViewModel.factory(services, clock, ruleId) }
    val viewModel: RecurringEditViewModel = viewModel(factory = factory)
    val state by viewModel.state.collectAsStateWithLifecycle()
    val latestNavigation by rememberUpdatedState(navigation)
    LaunchedEffect(state.saved) { if (state.saved) latestNavigation.done() }
    LaunchedEffect(state.notFound) { if (state.notFound) latestNavigation.notFound() }
    val actions = remember(viewModel) { RecurringEditActions(onChange = viewModel::onChange, save = viewModel::submit) }
    RecurringEditScreen(state, actions, onBack = { latestNavigation.back() }, modifier = modifier)
}
