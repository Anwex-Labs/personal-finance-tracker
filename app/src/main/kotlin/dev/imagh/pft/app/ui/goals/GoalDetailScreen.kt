package dev.imagh.pft.app.ui.goals

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.imagh.pft.R
import dev.imagh.pft.app.ui.common.BottomActionBar
import dev.imagh.pft.app.ui.common.BottomBarAction
import dev.imagh.pft.app.ui.common.CollapsingHeaderScaffold
import dev.imagh.pft.app.ui.common.HeaderIconButton
import dev.imagh.pft.app.ui.common.HeaderStyle
import dev.imagh.pft.app.ui.common.MoneySemantic
import dev.imagh.pft.app.ui.common.MoneySize
import dev.imagh.pft.app.ui.common.MoneyText
import dev.imagh.pft.app.ui.theme.PftSymbol
import dev.imagh.pft.app.ui.transactions.rowTexts

/**
 * One goal, drawn from [state] alone (slice G5c, plan GD12, GD13).
 *
 * - **Header.** A dashboard header on the plain canvas: the goal's name, "Archived" under it for an archived goal,
 *   and what is saved as the hero (positive once the target is met, never signed, spoken "Saved") with
 *   "of ₹1,00,000.00" as its caption. Back at the start and, for a goal that was found, an overflow at the end with
 *   **Archive** (or **Unarchive**) and **Delete**. Delete asks nothing: it is undone by the Undo the Goals list offers.
 * - **Body.** The meter, the line under it and the note, then the **Contributions** (the newest, then "and 2
 *   earlier"), each a transaction row dated in the user's zone that opens its detail; last the **History** (what
 *   happened to the goal, newest first, from the audit trail: the shared history block, as on the loan detail); see
 *   `goalDetailBody`.
 * - **Actions.** The bottom bar has Edit. The menu and Edit are off while an action is in flight.
 *
 * Nothing is drawn but the header until [GoalDetailUiState.loaded] and the goal was found. It holds no ViewModel, so
 * tests and goldens draw it from fake data; [GoalDetailRoute] wires the real one.
 *
 * @param state what to show.
 * @param actions what the buttons and the rows do.
 * @param snackbars the state behind the host this screen renders.
 */
@Composable
internal fun GoalDetailScreen(
    state: GoalDetailUiState,
    actions: GoalDetailActions,
    snackbars: SnackbarHostState,
    modifier: Modifier = Modifier,
) {
    val texts = rememberGoalTexts()
    val words = rememberGoalDetailWords()
    val rowTexts = rowTexts()
    val read = state.read
    val model = remember(read, texts, words) { read?.let { GoalDetailMapper.model(it, texts, words) } }
    val zone = state.zone
    val today = state.today
    val open = actions.onOpenTransaction
    val rows =
        remember(read, rowTexts, words, zone, today, open) {
            val style = ContributionStyle(rowTexts, words.contributions, zone, today)
            read?.let { GoalDetailMapper.rows(it, style, open) }.orEmpty()
        }
    CollapsingHeaderScaffold(
        title = model?.title ?: stringResource(R.string.goal_detail_title),
        modifier = modifier,
        style = HeaderStyle.Dashboard,
        subtitle = model?.subtitle,
        hero =
            model?.let {
                { MoneyText(it.saved, MoneySemantic.Saved(it.reached), size = MoneySize.Hero) }
            },
        heroCaption = model?.ofTarget,
        actions = { HeaderActions(model?.archived, state.working, actions) },
        bottomBar = model?.let { { EditBar(state.working, actions.onEdit) } },
        snackbarHost = { SnackbarHost(snackbars) },
    ) {
        if (model != null) goalDetailBody(model, rows, read?.history, zone)
    }
}

/** Back at the start, and for a goal that was found ([archived] is not null) the overflow at the end. */
@Composable
private fun RowScope.HeaderActions(
    archived: Boolean?,
    working: Boolean,
    actions: GoalDetailActions,
) {
    HeaderIconButton(PftSymbol.BACK, stringResource(R.string.form_back), actions.onBack)
    if (archived == null) return
    Spacer(Modifier.weight(1f))
    var menuOpen by rememberSaveable { mutableStateOf(false) }
    Box {
        HeaderIconButton(
            PftSymbol.OVERFLOW,
            stringResource(R.string.goal_detail_more_options),
            onClick = { menuOpen = true },
            enabled = !working,
        )
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            if (archived) {
                MenuItem(R.string.entity_action_unarchive, GoalAction.Unarchive, actions) { menuOpen = false }
            } else {
                MenuItem(R.string.entity_action_archive, GoalAction.Archive, actions) { menuOpen = false }
            }
            MenuItem(R.string.entity_action_delete, GoalAction.Delete, actions) { menuOpen = false }
        }
    }
}

/** One entry of the overflow: [label], then it closes the menu and does [action]. */
@Composable
private fun MenuItem(
    label: Int,
    action: GoalAction,
    actions: GoalDetailActions,
    closeMenu: () -> Unit,
) {
    DropdownMenuItem(
        text = { Text(stringResource(label)) },
        onClick = {
            closeMenu()
            actions.onAction(action)
        },
    )
}

/** Edit as the one action of the bottom bar; it is off while an action is in flight. */
@Composable
private fun EditBar(
    working: Boolean,
    onEdit: () -> Unit,
) {
    BottomActionBar(BottomBarAction(stringResource(R.string.entity_action_edit), !working, onEdit))
}
