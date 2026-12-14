package dev.imagh.pft.app.ui.budgets

import androidx.annotation.StringRes
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.imagh.pft.R
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.ui.common.AmountField
import dev.imagh.pft.app.ui.common.DateField
import dev.imagh.pft.app.ui.common.EditFormScaffold
import dev.imagh.pft.app.ui.common.Hint
import dev.imagh.pft.app.ui.common.NameField
import dev.imagh.pft.app.ui.common.ProblemLine
import dev.imagh.pft.app.ui.common.SegmentedChoice
import dev.imagh.pft.app.ui.common.SelectField
import dev.imagh.pft.app.ui.common.TagPicker
import dev.imagh.pft.app.ui.common.message
import dev.imagh.pft.app.ui.theme.PftSymbol
import dev.imagh.pft.budget.CountingMode
import dev.imagh.pft.budget.period.PeriodType
import java.time.Clock

/** Which sheet the form has open. Saved with the screen, so a rotation keeps it. */
private enum class BudgetSheet { NONE, PERIOD, CATEGORIES, TAGS }

/**
 * The budget create and edit form drawn from [state] alone, on the shared `EditFormScaffold`, with Save in the bottom
 * bar and Back in the header (plan BD12).
 *
 * - **Creating** shows the name, the limit, the period (a field that opens the five-choice [PeriodSheet]), "Starts
 *   on" (every type), "Ends on" (Fixed dates only), how it counts (By category or "I'll add them", with a one-line
 *   hint), the scope (By category only: All spending, or Choose with a Categories and a Tags field) and the alert
 *   level.
 * - **Editing** shows the name, the limit, the scope (an AUTO budget only) and the alert level; **the period, its
 *   dates and the counting mode are absent**, because they are fixed once created.
 * - **Each field shows its own error** from [state]; a refused scope shows under the scope fields.
 * - **Nothing is drawn before the form has loaded** or once the budget was not found, and Save is disabled in both
 *   and while saving. After an unexpected failure a fixed "Couldn't save. Try again." line appears as a polite live
 *   region.
 *
 * It holds no ViewModel, so tests and goldens render it from fake data; [BudgetEditRoute] wires the real one.
 *
 * @param state what to show.
 * @param actions what each field and Save do.
 * @param onBack called when Back is tapped.
 */
@Composable
fun BudgetEditScreen(
    state: BudgetEditUiState,
    actions: BudgetEditActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var sheet by rememberSaveable { mutableStateOf(BudgetSheet.NONE) }
    EditFormScaffold(
        title = stringResource(if (state.editing) R.string.budget_edit_title else R.string.budget_new_title),
        onPrimary = actions.save,
        modifier = modifier,
        saving = state.saving || !state.loaded || state.notFound,
        onBack = onBack,
    ) {
        if (!state.loaded || state.notFound) return@EditFormScaffold
        item {
            NameField(
                stringResource(R.string.budget_name_label),
                state.name,
                onTextChange = { actions.onChange(BudgetEditChange.Name(it)) },
            )
        }
        item {
            AmountField(
                stringResource(R.string.budget_limit_label),
                state.limit,
                onTextChange = { actions.onChange(BudgetEditChange.Limit(it)) },
            )
        }
        if (!state.editing) periodFields(state, actions) { sheet = BudgetSheet.PERIOD }
        if (state.counting == CountingMode.AUTO) {
            scopeFields(state, actions, { sheet = BudgetSheet.CATEGORIES }) { sheet = BudgetSheet.TAGS }
        }
        item { AlertAtField(state.alertAt) { actions.onChange(BudgetEditChange.AlertAt(it)) } }
        if (state.saveFailed) item { ProblemLine(stringResource(R.string.form_save_failed)) }
    }
    Sheets(state, actions, sheet) { sheet = BudgetSheet.NONE }
}

/** The create-only fields: period, "Starts on", "Ends on" (Fixed dates), and how the budget counts. */
private fun LazyListScope.periodFields(
    state: BudgetEditUiState,
    actions: BudgetEditActions,
    openPeriod: () -> Unit,
) {
    item {
        val label = stringResource(R.string.budget_period_label)
        val value = stringResource(periodLabelRes(state.periodType))
        SelectField(label, value, "$label, $value", PftSymbol.EXPAND_MORE, openPeriod)
    }
    state.startsOn?.let { start ->
        item {
            DateField(
                stringResource(R.string.budget_starts_on_label),
                start,
                onDateChange = { actions.onChange(BudgetEditChange.StartsOn(it)) },
            )
        }
    }
    val end = state.endsOn
    if (state.periodType == PeriodType.CUSTOM && end != null) {
        item {
            DateField(
                stringResource(R.string.budget_ends_on_label),
                end,
                onDateChange = { actions.onChange(BudgetEditChange.EndsOn(it)) },
                error = state.endsError,
            )
        }
    }
    item {
        SegmentedChoice(
            caption = stringResource(R.string.budget_counting_label),
            options = listOf(CountingMode.AUTO, CountingMode.MANUAL),
            selected = state.counting,
            label = { stringResource(countingLabelRes(it)) },
            onSelect = { actions.onChange(BudgetEditChange.Counting(it)) },
        )
        Hint(stringResource(countingHintRes(state.counting)))
    }
}

/** The scope of a budget that counts by category: All spending or Choose, and, for Choose, the two pickers' fields. */
private fun LazyListScope.scopeFields(
    state: BudgetEditUiState,
    actions: BudgetEditActions,
    openCategories: () -> Unit,
    openTags: () -> Unit,
) {
    item {
        SegmentedChoice(
            caption = stringResource(R.string.budget_scope_label),
            options = listOf(false, true),
            selected = state.scopeChosen,
            label = { stringResource(if (it) R.string.budget_scope_choose else R.string.budget_scope_all) },
            onSelect = { actions.onChange(BudgetEditChange.ScopeChosen(it)) },
        )
    }
    if (!state.scopeChosen) return
    item {
        val label = stringResource(R.string.budget_scope_categories_label)
        val count = state.categoryIds.size
        val value = if (count == 0) "" else pluralStringResource(R.plurals.budget_scope_n_categories, count, count)
        val spoken = if (value.isEmpty()) label else "$label, $value"
        SelectField(label, value, spoken, PftSymbol.EXPAND_MORE, openCategories)
    }
    item {
        val label = stringResource(R.string.budget_scope_tags_label)
        val count = state.tagIds.size
        val value = if (count == 0) "" else pluralStringResource(R.plurals.budget_scope_n_tags, count, count)
        val spoken = if (value.isEmpty()) label else "$label, $value"
        SelectField(label, value, spoken, PftSymbol.EXPAND_MORE, openTags)
    }
    state.scopeError?.let { error -> item { ProblemLine(error.message()) } }
}

@StringRes
private fun countingLabelRes(mode: CountingMode): Int =
    when (mode) {
        CountingMode.AUTO -> R.string.budget_counting_auto
        CountingMode.MANUAL -> R.string.budget_counting_manual
    }

@StringRes
private fun countingHintRes(mode: CountingMode): Int =
    when (mode) {
        CountingMode.AUTO -> R.string.budget_counting_auto_hint
        CountingMode.MANUAL -> R.string.budget_counting_manual_hint
    }

/** The open sheet, if any. */
@Composable
private fun Sheets(
    state: BudgetEditUiState,
    actions: BudgetEditActions,
    sheet: BudgetSheet,
    close: () -> Unit,
) {
    when (sheet) {
        BudgetSheet.NONE -> Unit
        BudgetSheet.PERIOD ->
            PeriodSheet(state.periodType, { actions.onChange(BudgetEditChange.Period(it)) }, close)
        BudgetSheet.CATEGORIES ->
            CategoryScopePicker(
                state.choices.categories,
                state.categoryIds,
                { actions.onChange(BudgetEditChange.Categories(it)) },
                close,
            )
        BudgetSheet.TAGS ->
            TagPicker(state.choices.tags, state.tagIds, { actions.onChange(BudgetEditChange.Tags(it)) }, close)
    }
}

/**
 * The budget form wired to its [BudgetEditViewModel]: the only place that touches the ViewModel. When the budget is
 * saved it calls [BudgetEditNavigation.done] once; when the budget asked for does not exist it calls
 * [BudgetEditNavigation.notFound] once. The caller navigates away in both cases.
 *
 * @param services the open object graph the services are taken from.
 * @param clock gives the clock for "today" and the zone.
 * @param budgetId the budget to edit as it arrived in the route (untrusted text), or null to create.
 * @param navigation where saving, a missing budget and Back go.
 */
@Composable
fun BudgetEditRoute(
    services: AppServices,
    clock: () -> Clock,
    budgetId: String?,
    navigation: BudgetEditNavigation,
    modifier: Modifier = Modifier,
) {
    val factory = remember(services, budgetId) { BudgetEditViewModel.factory(services, clock, budgetId) }
    val viewModel: BudgetEditViewModel = viewModel(factory = factory)
    val state by viewModel.state.collectAsStateWithLifecycle()
    val latestNavigation by rememberUpdatedState(navigation)
    LaunchedEffect(state.saved) { if (state.saved) latestNavigation.done() }
    LaunchedEffect(state.notFound) { if (state.notFound) latestNavigation.notFound() }
    val actions = remember(viewModel) { BudgetEditActions(onChange = viewModel::onChange, save = viewModel::submit) }
    BudgetEditScreen(state, actions, onBack = { latestNavigation.back() }, modifier = modifier)
}
