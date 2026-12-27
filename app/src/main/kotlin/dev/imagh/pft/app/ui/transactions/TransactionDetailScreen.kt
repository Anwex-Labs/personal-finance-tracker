package dev.imagh.pft.app.ui.transactions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import dev.imagh.pft.R
import dev.imagh.pft.app.log.EntityAction
import dev.imagh.pft.app.ui.common.BottomActionBar
import dev.imagh.pft.app.ui.common.BottomBarAction
import dev.imagh.pft.app.ui.common.CollapsingHeaderScaffold
import dev.imagh.pft.app.ui.common.EmptyState
import dev.imagh.pft.app.ui.common.GroupedSection
import dev.imagh.pft.app.ui.common.HeaderIconButton
import dev.imagh.pft.app.ui.common.HeaderStyle
import dev.imagh.pft.app.ui.common.MoneySize
import dev.imagh.pft.app.ui.common.MoneyText
import dev.imagh.pft.app.ui.common.MoneyTone
import dev.imagh.pft.app.ui.common.StatusChip
import dev.imagh.pft.app.ui.loans.LoanPick
import dev.imagh.pft.app.ui.nav.sharedContainer
import dev.imagh.pft.app.ui.theme.PftSymbol
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.ledger.transaction.TxnState

/**
 * One transaction's detail (slice C C5a), drawn from [state] alone: the amount and its type, the facts, the items
 * when there is more than one, the actions that apply, who added it and from where, and its history.
 *
 * - **Facts.** Account (a transfer: from and to), date and time, category and tags (one item: as facts; several:
 *   in the Items section), note, bank reference and status. A fact that is not set is not shown.
 * - **Actions.** Edit and Delete are always in the bottom bar (dimmed while an action is under way). "Split into
 *   items" and "Mark verified" are rows that appear only where they apply ([TransactionDetail.canSplit],
 *   [TransactionDetail.canVerify]); a control that cannot act is never drawn.
 * - **Loans (slice F7a).** A linked expense shows the **Loan** fact ([TransactionDetailUiState.loanFact]; a tap opens
 *   the loan unless it was deleted). An expense also gets an overflow at the end of the header with
 *   [TransactionDetail.loanActions]: Link to a loan and Converted to EMI (each opens [LoanPickerHost]'s sheet) or
 *   Unlink from loan.
 * - **Goals (slice G6b).** A transaction counting towards a goal shows the **Goal** fact
 *   ([TransactionDetailUiState.goalFact]; a tap opens the goal unless it was deleted). The same overflow starts with
 *   [TransactionDetail.goalActions]: Add to goal (opens `GoalPickerSheet`) or Remove from goal. An income or a
 *   transfer has only that. Nothing offered, no overflow; it dims while an action is under way.
 * - **Money.** The amount is the transaction's magnitude; an expense is neutral, an income green, a transfer unsigned
 *   (the same meanings as the rows). An unverified transaction says "Needs review" in words, not only in colour.
 * - **History.** The audit rows mapped to words ([TransactionHistoryMapper]), newest first, in the shared
 *   `AuditHistoryList`.
 * - **Tab bar.** The detail is not a tab root, so the host hides the bar; the bottom bar is the screen's own.
 *
 * @param state what to show.
 * @param actions what the screen can do.
 * @param snackbarHost the host the route shows its messages on.
 * @param sharedKey the shared-element key pairing the screen with the row it grew from (slice C C6), or null for
 *   none; see `sharedContainer`.
 */
@Composable
internal fun TransactionDetailScreen(
    state: TransactionDetailUiState,
    actions: DetailActions,
    modifier: Modifier = Modifier,
    snackbarHost: @Composable () -> Unit = {},
    sharedKey: String? = null,
) {
    val detail = state.detail
    val texts = rowTexts()
    val title =
        detail?.transaction?.title?.takeIf { it.isNotBlank() }
            ?: detail?.let { texts.typeLabel(it.transaction.type) }
            ?: stringResource(R.string.transaction_detail_title)
    val backLabel = stringResource(R.string.form_back)
    val editLabel = stringResource(R.string.transaction_detail_edit)
    val deleteLabel = stringResource(R.string.transaction_detail_delete)
    val offered = detail?.let { it.goalActions + it.loanActions }.orEmpty()
    var picking by rememberSaveable { mutableStateOf<LoanPick?>(null) }
    var pickingGoal by rememberSaveable { mutableStateOf(false) }
    // A pick's write can land before its sheet has slid out: the sheet then leaves without onDismiss, so a choice the
    // loaded detail no longer offers is forgotten here. Before the detail is loaded, a restored one is kept.
    SideEffect {
        if (detail == null) return@SideEffect
        if (picking?.let { it.action !in offered } == true) picking = null
        if (EntityAction.LINK_GOAL !in offered) pickingGoal = false
    }
    CollapsingHeaderScaffold(
        title = title,
        modifier = modifier.sharedContainer(sharedKey),
        style = HeaderStyle.Standard,
        actions = {
            HeaderIconButton(PftSymbol.BACK, backLabel, actions.onBack)
            DetailLinkMenu(offered, enabled = !state.busy) { action ->
                chooseLink(action, actions, { picking = it }, { pickingGoal = true })
            }
        },
        bottomBar =
            detail?.let {
                {
                    BottomActionBar(
                        primary = BottomBarAction(editLabel, enabled = !state.busy, onClick = actions.onEdit),
                        secondary = BottomBarAction(deleteLabel, enabled = !state.busy, onClick = actions.onDelete),
                    )
                }
            },
        snackbarHost = snackbarHost,
    ) {
        when {
            state.notFound -> item(key = "not-found") { EmptyState(stringResource(R.string.transactions_not_found)) }
            detail != null -> detailItems(state, detail, actions)
        }
    }
    LoanPickerHost(picking, offered, state.loanChoices, actions.loans) { picking = it }
    val addingToGoal = pickingGoal && EntityAction.LINK_GOAL in offered
    GoalPickerHost(addingToGoal, state.goalChoices, actions.goals) { pickingGoal = false }
}

/**
 * What an overflow item means: an unlink goes straight to [actions], a link opens its picker through [pickLoan] or
 * [pickGoal].
 */
private fun chooseLink(
    action: EntityAction,
    actions: DetailActions,
    pickLoan: (LoanPick) -> Unit,
    pickGoal: () -> Unit,
) {
    when (action) {
        EntityAction.LINK_LOAN -> pickLoan(LoanPick.Link)
        EntityAction.CONVERT -> pickLoan(LoanPick.Convert)
        EntityAction.UNLINK_LOAN -> actions.loans.onUnlink()
        EntityAction.LINK_GOAL -> pickGoal()
        EntityAction.UNLINK_GOAL -> actions.goals.onUnlink()
        else -> Unit
    }
}

private fun LazyListScope.detailItems(
    state: TransactionDetailUiState,
    detail: TransactionDetail,
    actions: DetailActions,
) {
    item(key = "amount") { AmountHeader(detail) }
    item(key = "facts") { FactsSection(state, detail, actions.loans.onOpenLoan, actions.goals.onOpenGoal) }
    if (detail.lines.size > 1) {
        item(key = "items-heading") { SectionHeading(stringResource(R.string.transaction_items_title)) }
        item(key = "items") { ItemsList(state, detail) }
    }
    if (detail.canSplit || detail.canVerify) {
        item(key = "actions") { ActionRows(detail, actions) }
    }
    item(key = "origin") { Origin(state, detail.transaction) }
    item(key = "history-heading") { SectionHeading(stringResource(R.string.transaction_detail_history)) }
    item(key = "history") { History(state) }
    item(key = "end") { Spacer(Modifier.height(PftTheme.spacing.xl)) }
}

/** The amount in the detail's own size, its type said in words by the money text, and a "Needs review" chip. */
@Composable
private fun AmountHeader(detail: TransactionDetail) {
    val spacing = PftTheme.spacing
    val transaction = detail.transaction
    val unverified = transaction.state == TxnState.UNVERIFIED || detail.into?.state == TxnState.UNVERIFIED
    Column(
        Modifier.fillMaxWidth().padding(horizontal = spacing.gutter + spacing.xs, vertical = spacing.md),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        MoneyText(transaction.amount, TransactionRowMapper.semanticOf(transaction.type), size = MoneySize.Large)
        if (unverified) StatusChip(stringResource(R.string.transaction_needs_review), MoneyTone.Warning)
    }
}

/** A section's heading, announced as one. */
@Composable
internal fun SectionHeading(text: String) {
    val spacing = PftTheme.spacing
    Text(
        text,
        Modifier
            .fillMaxWidth()
            .padding(start = spacing.gutter + spacing.xs, end = spacing.gutter, top = spacing.xl, bottom = spacing.sm)
            .semantics { heading() },
        color = MaterialTheme.colorScheme.onSurface,
        style = MaterialTheme.typography.titleSmall,
    )
}

/** The actions that are rows, each only where it applies. */
@Composable
private fun ActionRows(
    detail: TransactionDetail,
    actions: DetailActions,
) {
    val spacing = PftTheme.spacing
    val split = stringResource(R.string.transaction_split_action)
    val verify = stringResource(R.string.transaction_detail_verify)
    GroupedSection(Modifier.padding(top = spacing.lg)) {
        if (detail.canSplit) row(onClick = actions.onSplit) { ActionText(split) }
        if (detail.canVerify) row(onClick = actions.onVerify) { ActionText(verify) }
    }
}

/** The words of an action row in a grouped island (named consumers: the transaction detail and the loan detail). */
@Composable
internal fun ActionText(text: String) {
    Text(
        text,
        Modifier.padding(horizontal = PftTheme.spacing.lg, vertical = PftTheme.spacing.md),
        color = MaterialTheme.colorScheme.onSurface,
        style = MaterialTheme.typography.bodyLarge,
    )
}
