package dev.imagh.pft.app.ui.goals

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.imagh.pft.R
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.ui.common.AmountField
import dev.imagh.pft.app.ui.common.EditFormScaffold
import dev.imagh.pft.app.ui.common.NameField
import dev.imagh.pft.app.ui.common.OptionalDateField
import dev.imagh.pft.app.ui.common.OptionalDateWords
import dev.imagh.pft.app.ui.common.ProblemLine
import java.time.Clock
import java.time.LocalDate

/**
 * The goal create and edit form drawn from [state] alone, on the shared `EditFormScaffold`, with Save in the bottom
 * bar and Back in the header (slice G5b, plan GD12).
 *
 * - **Fields**, the same when creating and when editing: the name, the target amount, the target date (optional:
 *   "Not set" until picked, with a clear button once it is) and the amount already saved (optional: blank is zero),
 *   with a line saying what that is. An error takes the line's place.
 * - **Each field shows its own error** from [state]; a name another goal has shows under the name.
 * - **Nothing is drawn before the form has loaded** or once the goal was not found, and Save is disabled in both and
 *   while saving. After an unexpected failure a fixed "Couldn't save. Try again." line appears as a polite live
 *   region.
 *
 * It holds no ViewModel, so tests and goldens render it from fake data; [GoalEditRoute] wires the real one.
 *
 * @param state what to show.
 * @param actions what each field and Save do.
 * @param today the day whose month the date dialog opens on while there is no target date.
 * @param onBack called when Back is tapped.
 */
@Composable
internal fun GoalEditScreen(
    state: GoalEditUiState,
    actions: GoalEditActions,
    today: LocalDate,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    EditFormScaffold(
        title = stringResource(if (state.editing) R.string.goal_edit_title else R.string.goal_new_title),
        onPrimary = actions.save,
        modifier = modifier,
        saving = state.saving || !state.loaded || state.notFound,
        onBack = onBack,
    ) {
        if (!state.loaded || state.notFound) return@EditFormScaffold
        item {
            NameField(
                stringResource(R.string.goal_name_label),
                state.name,
                onTextChange = { actions.onChange(GoalEditChange.Name(it)) },
            )
        }
        item {
            AmountField(
                stringResource(R.string.goal_target_label),
                state.target,
                onTextChange = { actions.onChange(GoalEditChange.Target(it)) },
            )
        }
        item {
            OptionalDateField(
                label = stringResource(R.string.goal_date_label),
                date = state.targetDate,
                onDateChange = { actions.onChange(GoalEditChange.TargetDate(it)) },
                words =
                    OptionalDateWords(
                        empty = stringResource(R.string.goal_date_not_set),
                        clear = stringResource(R.string.goal_date_clear),
                    ),
                opensOn = today,
            )
        }
        item {
            AmountField(
                stringResource(R.string.goal_saved_label),
                state.savedBefore,
                onTextChange = { actions.onChange(GoalEditChange.SavedBefore(it)) },
                imeAction = ImeAction.Done,
                hint = stringResource(R.string.goal_saved_hint),
            )
        }
        if (state.saveFailed) item { ProblemLine(stringResource(R.string.form_save_failed)) }
    }
}

/**
 * What the goal form does.
 *
 * @property onChange applies one edit of a field.
 * @property save Save was tapped.
 */
internal class GoalEditActions(
    val onChange: (GoalEditChange) -> Unit,
    val save: () -> Unit,
)

/**
 * Where the goal form can go.
 *
 * @property done the goal was saved.
 * @property notFound the goal asked for does not exist.
 * @property back Back was tapped.
 */
internal class GoalEditNavigation(
    val done: () -> Unit,
    val notFound: () -> Unit,
    val back: () -> Unit,
)

/**
 * The goal form wired to its [GoalEditViewModel]: the only place that touches the ViewModel. When the goal is saved
 * it calls [GoalEditNavigation.done] once; when the goal asked for does not exist it calls
 * [GoalEditNavigation.notFound] once. The caller navigates away in both cases.
 *
 * @param services the open object graph the services are taken from.
 * @param clock gives the clock for "today" and the zone.
 * @param goalId the goal to edit as it arrived in the route (untrusted text), or null to create.
 * @param navigation where saving, a missing goal and Back go.
 */
@Composable
internal fun GoalEditRoute(
    services: AppServices,
    clock: () -> Clock,
    goalId: String?,
    navigation: GoalEditNavigation,
    modifier: Modifier = Modifier,
) {
    val factory = remember(services, goalId) { GoalEditViewModel.factory(services, clock, goalId) }
    val viewModel: GoalEditViewModel = viewModel(factory = factory)
    val state by viewModel.state.collectAsStateWithLifecycle()
    val today = remember(clock) { LocalDate.now(clock()) }
    val latestNavigation by rememberUpdatedState(navigation)
    LaunchedEffect(state.saved) { if (state.saved) latestNavigation.done() }
    LaunchedEffect(state.notFound) { if (state.notFound) latestNavigation.notFound() }
    val actions = remember(viewModel) { GoalEditActions(onChange = viewModel::onChange, save = viewModel::submit) }
    GoalEditScreen(state, actions, today, onBack = { latestNavigation.back() }, modifier = modifier)
}
