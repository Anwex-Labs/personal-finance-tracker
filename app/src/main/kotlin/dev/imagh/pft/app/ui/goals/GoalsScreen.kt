package dev.imagh.pft.app.ui.goals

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
import java.time.Clock

/**
 * The Goals list, drawn from [state] alone (slice G5a, plan GD12): the shared `EntityListScreen` over rows from
 * [GoalRowMapper], a pushed screen with a Back arrow (it is not a tab). The **active** goals come first (a reached
 * goal stays among them), then **Archived (n)**, collapsed until its header is tapped.
 *
 * The subtitle counts the active goals ("3 active"; "None yet" with no goals at all). There is no add button and no
 * row is tappable: the goal form and detail do not exist yet, and a control that does nothing is never drawn.
 * Nothing is listed, and "No goals yet" is not said, until [GoalsUiState.loaded].
 *
 * @param state what to show.
 * @param back pops to where the list was opened from (More).
 */
@Composable
internal fun GoalsScreen(
    state: GoalsUiState,
    back: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val texts = rememberGoalTexts()
    EntityListScreen(
        title = stringResource(R.string.goals_title),
        active = state.lists.active.map { GoalRowMapper.row(it, texts, onClick = null) },
        archived = state.lists.archived.map { GoalRowMapper.row(it, texts, onClick = null) },
        emptyMessage = stringResource(R.string.goals_empty),
        onBack = back,
        modifier = modifier,
        loaded = state.loaded,
        subtitle = if (state.loaded) GoalRowMapper.subtitle(state.lists, texts) else null,
        emptyDetail = stringResource(R.string.goals_empty_detail),
    )
}

/**
 * The Goals list wired to its [GoalsViewModel]: the only place that touches the ViewModel. `LifecycleResumeEffect`
 * calls [GoalsViewModel.onResume], which reads again whenever the screen resumes except the first time (the read made
 * on creation covers it), so a change made on another screen shows up on return.
 *
 * @param services the open object graph the goal overview is taken from.
 * @param clock gives the clock for each read; its day in its zone is "today".
 * @param back pops to where the list was opened from (More).
 */
@Composable
internal fun GoalsRoute(
    services: AppServices,
    clock: () -> Clock,
    back: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val factory = remember(services, clock) { GoalsViewModel.factory(services, clock) }
    val viewModel: GoalsViewModel = viewModel(factory = factory)
    val state by viewModel.state.collectAsStateWithLifecycle()

    LifecycleResumeEffect(viewModel) {
        viewModel.onResume()
        onPauseOrDispose {}
    }

    val latestBack by rememberUpdatedState(back)
    GoalsScreen(state, back = { latestBack() }, modifier = modifier)
}
