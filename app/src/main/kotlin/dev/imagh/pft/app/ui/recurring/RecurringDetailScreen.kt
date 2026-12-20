package dev.imagh.pft.app.ui.recurring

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
import dev.imagh.pft.app.ui.common.MoneySize
import dev.imagh.pft.app.ui.common.MoneyText
import dev.imagh.pft.app.ui.theme.PftSymbol
import dev.imagh.pft.recurring.RuleStatus

/**
 * One recurring rule, drawn from [state] alone (slice E E4d, plan ED18).
 *
 * - **Header.** A dashboard header on the plain canvas: the rule's name (a subscription's provider), "Every month ·
 *   next 1 Jan" (or "Paused since 3 Nov", "Stopped since 3 Nov") under it and the rule's amount as the hero. Back at
 *   the start; for a rule that is not deleted, an overflow at the end with **Cancel rule** (not for a cancelled one)
 *   and **Delete rule**. Neither asks twice: cancelling is undone by Resume and a delete by the Undo the list offers.
 * - **Body.** The status in words ("Subscription", "Active" / "Paused" / "Cancelled"), "Needs attention: account
 *   archived" when a record the rule uses can no longer be used, the facts, and **Dates**: the next date with
 *   **Confirm early** and **Skip** (both open the confirm sheet), then the newest dates. A date that was added opens
 *   its transaction, a waiting one the sheet; a skipped one, or one whose transaction was deleted, is not tappable.
 * - **Actions.** The bottom bar has Edit and, by status, Pause or Resume. Every button is off while an action is in
 *   flight. The confirm sheet is the shared [ConfirmOccurrenceSheet].
 *
 * - **History.** Last in the body: what happened to the rule and its dates, newest first, from the audit trail (the
 *   shared history block, as the budget and the transaction detail draw theirs).
 *
 * Nothing is drawn but the header until [RecurringDetailUiState.loaded] and the rule was found.
 *
 * @param state what to show.
 * @param actions what the buttons, the rows and the sheet do.
 * @param snackbars the state behind the host this screen renders.
 * @param sheetFailure a fixed failure message to show inside the open confirm sheet, or null.
 */
@Composable
internal fun RecurringDetailScreen(
    state: RecurringDetailUiState,
    actions: RecurringDetailActions,
    snackbars: SnackbarHostState,
    modifier: Modifier = Modifier,
    sheetFailure: String? = null,
) {
    val texts = rememberRecurringTexts()
    val words = rememberRecurringDetailWords()
    val read = state.read
    val today = state.today
    val model =
        remember(read, today, texts, words) { read?.let { RecurringDetailMapper.model(it, today, texts, words) } }
    val status = read?.detail?.rule?.status
    CollapsingHeaderScaffold(
        title = model?.title ?: stringResource(R.string.recurring_detail_title),
        modifier = modifier,
        style = HeaderStyle.Dashboard,
        subtitle = model?.subtitle,
        hero = model?.let { { MoneyText(it.amount.amount, it.amount.semantic, size = MoneySize.Hero) } },
        actions = { HeaderActions(status, read?.detail?.rule?.loanId != null, state.working, actions) },
        bottomBar = status?.let { { DetailBottomBar(it, state.working, actions) } },
        snackbarHost = { SnackbarHost(snackbars) },
    ) {
        if (model != null) detailBody(model, state.working, actions, read?.history, state.zone)
    }
    state.sheet?.let { ConfirmOccurrenceSheet(it, today, actions.sheet, failure = sheetFailure) }
}

/**
 * Back at the start, and for a rule that was found the overflow with Cancel (not when cancelled) and Delete. An EMI
 * rule ([managedByLoan]) has no Delete, since only its loan deletes it, and no overflow at all once cancelled.
 */
@Composable
private fun RowScope.HeaderActions(
    status: RuleStatus?,
    managedByLoan: Boolean,
    working: Boolean,
    actions: RecurringDetailActions,
) {
    HeaderIconButton(PftSymbol.BACK, stringResource(R.string.form_back), actions.onBack)
    if (status == null) return
    Spacer(Modifier.weight(1f))
    val canCancel = status != RuleStatus.CANCELLED
    if (managedByLoan && !canCancel) return
    var menuOpen by rememberSaveable { mutableStateOf(false) }
    Box {
        HeaderIconButton(
            PftSymbol.OVERFLOW,
            stringResource(R.string.recurring_detail_more_options),
            onClick = { menuOpen = true },
            enabled = !working,
        )
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            if (canCancel) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.recurring_action_cancel)) },
                    onClick = {
                        menuOpen = false
                        actions.onAction(DetailAction.Cancel)
                    },
                )
            }
            if (!managedByLoan) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.recurring_action_delete)) },
                    onClick = {
                        menuOpen = false
                        actions.onAction(DetailAction.Delete)
                    },
                )
            }
        }
    }
}

/** Edit as the primary action and, beside it, Pause for an active rule or Resume for a paused or cancelled one. */
@Composable
private fun DetailBottomBar(
    status: RuleStatus,
    working: Boolean,
    actions: RecurringDetailActions,
) {
    val toggle =
        if (status == RuleStatus.ACTIVE) {
            BottomBarAction(stringResource(R.string.recurring_action_pause), !working) {
                actions.onAction(DetailAction.Pause)
            }
        } else {
            BottomBarAction(stringResource(R.string.recurring_action_resume), !working) {
                actions.onAction(DetailAction.Resume)
            }
        }
    BottomActionBar(
        BottomBarAction(stringResource(R.string.entity_action_edit), !working, actions.onEdit),
        secondary = toggle,
    )
}
