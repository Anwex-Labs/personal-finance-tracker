package dev.imagh.pft.app.ui.goals

import androidx.compose.material3.SnackbarHost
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
import dev.imagh.pft.app.ui.common.EntityListScreen
import dev.imagh.pft.app.ui.common.RowAction
import java.time.Clock

/**
 * The Goals list, drawn from [state] alone (slice G5a, plan GD12): the shared `EntityListScreen` over rows from
 * [GoalRowMapper], a pushed screen with a Back arrow (it is not a tab). The **active** goals come first (a reached
 * goal stays among them), then **Archived (n)**, collapsed until its header is tapped.
 *
 * The subtitle counts the active goals ("3 active"; "None yet" with no goals at all). The add button (also the empty
 * state's button) opens the goal form. No row is tappable: the goal detail does not exist yet, and a control that
 * does nothing is never drawn. Nothing is listed, and "No goals yet" is not said, until [GoalsUiState.loaded].
 *
 * @param state what to show.
 * @param back pops to where the list was opened from (More).
 * @param add opens the form for a new goal.
 * @param snackbarHost where the route's snackbar shows.
 */
@Composable
internal fun GoalsScreen(
    state: GoalsUiState,
    back: () -> Unit,
    add: () -> Unit,
    modifier: Modifier = Modifier,
    snackbarHost: @Composable () -> Unit = {},
) {
    val texts = rememberGoalTexts()
    EntityListScreen(
        title = stringResource(R.string.goals_title),
        active = state.lists.active.map { GoalRowMapper.row(it, texts, onClick = null) },
        archived = state.lists.archived.map { GoalRowMapper.row(it, texts, onClick = null) },
        emptyMessage = stringResource(R.string.goals_empty),
        onBack = back,
        modifier = modifier,
        add = RowAction(stringResource(R.string.goals_add), add),
        snackbarHost = snackbarHost,
        loaded = state.loaded,
        subtitle = if (state.loaded) GoalRowMapper.subtitle(state.lists, texts) else null,
        emptyDetail = stringResource(R.string.goals_empty_detail),
    )
}

/**
 * The Goals list wired to its [GoalsViewModel]: the only place that touches the ViewModel. `LifecycleResumeEffect`
 * calls [GoalsViewModel.onResume], which reads again whenever the screen resumes except the first time (the read made
 * on creation covers it), so a change made on another screen (the form) shows up on return.
 *
 * **Not found.** When the goal form was opened for a goal that no longer exists, the caller sets [notFound] and this
 * shows "That goal no longer exists", then calls [onNotFoundShown].
 *
 * @param services the open object graph the goal overview is taken from.
 * @param clock gives the clock for each read; its day in its zone is "today".
 * @param navigation where Back and the add button go.
 * @param notFound true while a "no longer exists" message is waiting to be shown.
 * @param onNotFoundShown the message was shown; the caller clears [notFound].
 */
@Composable
internal fun GoalsRoute(
    services: AppServices,
    clock: () -> Clock,
    navigation: GoalsNavigation,
    notFound: Boolean,
    onNotFoundShown: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val factory = remember(services, clock) { GoalsViewModel.factory(services, clock) }
    val viewModel: GoalsViewModel = viewModel(factory = factory)
    val state by viewModel.state.collectAsStateWithLifecycle()

    LifecycleResumeEffect(viewModel) {
        viewModel.onResume()
        onPauseOrDispose {}
    }

    val snackbars = remember { SnackbarHostState() }
    val notFoundText = stringResource(R.string.goals_not_found)
    LaunchedEffect(notFound) {
        if (notFound) {
            snackbars.showSnackbar(notFoundText)
            onNotFoundShown()
        }
    }

    val latestNavigation by rememberUpdatedState(navigation)
    GoalsScreen(
        state,
        back = { latestNavigation.back() },
        add = { latestNavigation.add() },
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbars) },
    )
}

/**
 * Where the Goals list can go.
 *
 * @property back pops to where the list was opened from (More).
 * @property add opens the form for a new goal.
 */
internal class GoalsNavigation(
    val back: () -> Unit,
    val add: () -> Unit,
)
