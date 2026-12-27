package dev.imagh.pft.app.ui.goals

import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import dev.imagh.pft.app.ui.common.RowAction
import dev.imagh.pft.app.ui.recurring.rememberSheetFailure
import dev.imagh.pft.app.ui.transactions.Returned
import dev.imagh.pft.app.ui.transactions.ReturnedMessages
import dev.imagh.pft.ledger.goal.GoalSummary
import dev.imagh.pft.ledger.ids.GoalId
import java.time.Clock

/**
 * The Goals list, drawn from [state] alone (slice G5a, plan GD12): the shared `EntityListScreen` over rows from
 * [GoalRowMapper], a pushed screen with a Back arrow (it is not a tab). The **active** goals come first (a reached
 * goal stays among them), then **Archived (n)**, collapsed until its header is tapped.
 *
 * The subtitle counts the active goals ("3 active"; "None yet" with no goals at all). The add button (also the empty
 * state's button) opens the goal form, and a row, active or archived, opens that goal's detail. Nothing is listed, and
 * "No goals yet" is not said, until [GoalsUiState.loaded].
 *
 * @param state what to show.
 * @param back pops to where the list was opened from (More).
 * @param add opens the form for a new goal.
 * @param open opens a goal's detail.
 * @param snackbarHost where the route's snackbar shows.
 */
@Composable
internal fun GoalsScreen(
    state: GoalsUiState,
    back: () -> Unit,
    add: () -> Unit,
    open: (GoalId) -> Unit,
    modifier: Modifier = Modifier,
    snackbarHost: @Composable () -> Unit = {},
) {
    val texts = rememberGoalTexts()

    fun row(summary: GoalSummary) = GoalRowMapper.row(summary, texts) { open(summary.goal.meta.id) }

    EntityListScreen(
        title = stringResource(R.string.goals_title),
        active = state.lists.active.map(::row),
        archived = state.lists.archived.map(::row),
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
 * on creation covers it), so a change made on another screen (the form, the detail) shows up on return.
 *
 * It also says what the goal detail or form left for it ([Returned]): "That goal no longer exists", and "Goal deleted"
 * with **Undo**, which restores the goal with its contributions ([GoalsViewModel.restore]). A failed Undo shows its
 * fixed "Couldn't undo. Try again." message.
 *
 * @param services the open object graph the goal overview is taken from.
 * @param clock gives the clock for each read; its day in its zone is "today".
 * @param navigation where Back, the add button and a row go.
 * @param returned what a pushed goal screen left for this one: a not-found message and a delete to offer Undo for.
 */
@Composable
internal fun GoalsRoute(
    services: AppServices,
    clock: () -> Clock,
    navigation: GoalsNavigation,
    returned: Returned,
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
    // The list opens no sheet, so a failed Undo is always said in the snackbar.
    rememberSheetFailure(state.failedAction, null, snackbars, viewModel::failureShown)
    ReturnedMessages(
        returned,
        snackbars,
        stringResource(R.string.goals_not_found),
        stringResource(R.string.goals_deleted),
        viewModel::restore,
    )

    val latestNavigation by rememberUpdatedState(navigation)
    GoalsScreen(
        state,
        back = { latestNavigation.back() },
        add = { latestNavigation.add() },
        open = { latestNavigation.open(it) },
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbars) },
    )
}

/**
 * Where the Goals list can go.
 *
 * @property back pops to where the list was opened from (More).
 * @property add opens the form for a new goal.
 * @property open opens a goal's detail.
 */
internal class GoalsNavigation(
    val back: () -> Unit,
    val add: () -> Unit,
    val open: (GoalId) -> Unit,
)
