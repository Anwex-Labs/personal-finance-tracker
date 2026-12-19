package dev.imagh.pft.app.ui.recurring

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.imagh.pft.R
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.ui.common.EntityListScreen
import dev.imagh.pft.app.ui.common.EntityRow
import dev.imagh.pft.app.ui.common.EntitySection
import dev.imagh.pft.app.ui.common.RowAction
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.transactions.Returned
import dev.imagh.pft.app.ui.transactions.ReturnedMessages
import dev.imagh.pft.ledger.category.Category
import dev.imagh.pft.recurring.RecurringRule
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop
import java.time.Clock

/**
 * The Recurring list, drawn from [state] alone (slice E E4b, plan ED16): the shared `EntityListScreen` over rows from
 * [RecurringRowMapper], a pushed screen with a Back arrow (it is not a tab). From the top:
 *
 * - **Needs you**, when a date is waiting: one row per waiting date (a rule can have several), with its chip
 *   (Overdue, Today) and its amount. A tap opens the [ConfirmOccurrenceSheet].
 * - **Active**: each active rule with its schedule line, its badge when it is a subscription and its amount. A tap
 *   opens the rule's detail when [RecurringActions.open] is set; without it the row is not tappable.
 * - **Paused and cancelled (n)**: the second section, collapsed until its header is tapped, each row with a "Paused
 *   since 3 Nov" or "Cancelled" chip.
 *
 * The subtitle counts the active rules ("3 active"). The add button (and the empty state's "Add rule") shows when
 * [RecurringActions.add] is set. Nothing is listed, and "No recurring rules yet" is not said, until
 * [RecurringUiState.loaded]. The "Needs you" and "Active" headings are headings for TalkBack, and are drawn in the
 * list's header slot, since the rows under them are the list's own.
 *
 * @param state what to show.
 * @param actions what the rows, the sheet and the buttons do.
 * @param snackbars the state behind the host this screen renders.
 * @param sheetFailure a fixed failure message to show inside the open confirm sheet (a snackbar would sit behind the
 *   sheet), or null.
 */
@Composable
internal fun RecurringScreen(
    state: RecurringUiState,
    actions: RecurringActions,
    snackbars: SnackbarHostState,
    modifier: Modifier = Modifier,
    sheetFailure: String? = null,
) {
    val texts = rememberRecurringTexts()
    val today = state.today
    val addLabel = stringResource(R.string.recurring_add)

    fun categoryOf(rule: RecurringRule): Category? = rule.categoryId?.let(state.categories::get)
    val open = actions.open
    val needsYou =
        state.lists.needsYou.map {
            RecurringRowMapper.needsYouRow(it, today, texts, categoryOf(it.rule)) { actions.openDue(it) }
        }
    val active =
        state.lists.active.map { summary ->
            val id = summary.rule.meta.id
            RecurringRowMapper.activeRow(summary, today, texts, categoryOf(summary.rule), open?.let { { it(id) } })
        }
    val inactive =
        state.lists.inactive.map { summary ->
            val id = summary.rule.meta.id
            RecurringRowMapper.inactiveRow(summary, today, texts, categoryOf(summary.rule), open?.let { { it(id) } })
        }

    EntityListScreen(
        title = stringResource(R.string.recurring_title),
        active = active,
        archived = inactive,
        emptyMessage = stringResource(R.string.recurring_empty),
        onBack = actions.back,
        modifier = modifier,
        add = actions.add?.let { RowAction(addLabel, it) },
        snackbarHost = { SnackbarHost(snackbars) },
        loaded = state.loaded,
        header =
            if (needsYou.isEmpty() &&
                active.isEmpty()
            ) {
                null
            } else {
                ({ Sections(needsYou, showActive = active.isNotEmpty()) })
            },
        subtitle = if (state.loaded) RecurringRowMapper.subtitle(state.lists.active.size, texts) else null,
        archivedLabel = R.string.recurring_inactive_header,
    )
    state.sheet?.let { ConfirmOccurrenceSheet(it, today, actions, failure = sheetFailure) }
}

/** "Needs you" over its rows, then the "Active" heading the list's own active rows follow. */
@Composable
private fun Sections(
    needsYou: List<EntityRow>,
    showActive: Boolean,
) {
    Column {
        if (needsYou.isNotEmpty()) {
            SectionLabel(stringResource(R.string.recurring_needs_you))
            EntitySection(needsYou)
        }
        if (showActive) SectionLabel(stringResource(R.string.recurring_active))
    }
}

/** A section's name: a heading for TalkBack, in the quiet text colour of the list's other section header. */
@Composable
private fun SectionLabel(text: String) {
    val spacing = PftTheme.spacing
    Text(
        text,
        Modifier
            .padding(start = spacing.gutter, end = spacing.gutter, top = spacing.lg, bottom = spacing.xs)
            .semantics { heading() },
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.titleSmall,
    )
}

/**
 * The Recurring list wired to its [RecurringViewModel]: the only place that touches the ViewModel.
 *
 * - **Reload on resume.** `LifecycleResumeEffect` calls [RecurringViewModel.onResume], which reads again whenever
 *   the screen resumes except the first time (the read made on creation covers it), so a change made on another
 *   screen shows up on return.
 * - **Reload on a catch-up run.** The foreground catch-up (plan ED14) is the app's only background writer. When
 *   [catchUpRuns] ticks while this screen is open it reads again, so a date that fell due appears without leaving.
 *   The value the counter has when the screen opens is not a tick.
 * - **Failures** show a fixed "Couldn't ... Try again." message and are then cleared: in a snackbar, or, while the
 *   confirm sheet is open (it would hide the snackbar), inside the sheet until the next attempt or until it closes.
 * - **What the detail left.** A rule that did not exist, or was just deleted, leaves a flag or its id in the entry's
 *   saved state; see [ReturnedMessages].
 *
 * @param services the open object graph the recurring services are taken from.
 * @param clock gives the clock for each read: its instant is "now" and its zone is the user's.
 * @param catchUpRuns the foreground catch-up's run counter; a screen with no trigger passes a flow that never ticks.
 * @param navigation where Back, the add button, a row's tap and a blocked sheet's Edit rule go.
 * @param returned what the rule detail left for this screen: a not-found message and a delete to offer Undo for.
 */
@Composable
internal fun RecurringRoute(
    services: AppServices,
    clock: () -> Clock,
    catchUpRuns: StateFlow<Int>,
    navigation: RecurringNavigation,
    returned: Returned,
    modifier: Modifier = Modifier,
) {
    val factory = remember(services) { RecurringViewModel.factory(services, clock) }
    val viewModel: RecurringViewModel = viewModel(factory = factory)
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbars = remember { SnackbarHostState() }

    LifecycleResumeEffect(viewModel) {
        viewModel.onResume()
        onPauseOrDispose {}
    }
    // A counter is a StateFlow, which replays its current value: drop it, it is not a tick.
    LaunchedEffect(viewModel, catchUpRuns) { catchUpRuns.drop(1).collect { viewModel.reload() } }

    val sheetFailure = rememberSheetFailure(state.failedAction, state.sheet, snackbars, viewModel::failureShown)
    ReturnedMessages(
        returned,
        snackbars,
        stringResource(R.string.recurring_not_found),
        stringResource(R.string.recurring_deleted),
        viewModel::restore,
    )

    val latestNavigation by rememberUpdatedState(navigation)
    val actions =
        remember(viewModel) {
            RecurringActions(
                openDue = viewModel::openSheet,
                changeSheet = viewModel::onSheetChange,
                dismissSheet = viewModel::dismissSheet,
                confirm = viewModel::confirm,
                skip = viewModel::skip,
                add = { latestNavigation.add() },
                open = { latestNavigation.open(it) },
                editRule = { latestNavigation.editRule(it) },
                back = { latestNavigation.back() },
            )
        }
    RecurringScreen(state, actions, snackbars, modifier, sheetFailure)
}
