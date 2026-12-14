package dev.imagh.pft.app.ui.budgets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dev.imagh.pft.R
import dev.imagh.pft.app.ui.common.AuditHistoryList
import dev.imagh.pft.app.ui.common.DayGroup
import dev.imagh.pft.app.ui.common.EmptyState
import dev.imagh.pft.app.ui.common.FactsSection
import dev.imagh.pft.app.ui.common.ProgressMeter
import dev.imagh.pft.app.ui.common.StatusChip
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.transactions.SectionHeading
import dev.imagh.pft.app.ui.transactions.TransactionRowMapper
import dev.imagh.pft.app.ui.transactions.historyTexts
import dev.imagh.pft.app.ui.transactions.routeId
import dev.imagh.pft.app.ui.transactions.rowTexts
import dev.imagh.pft.budget.BudgetDetail
import dev.imagh.pft.budget.CountingMode
import dev.imagh.pft.ledger.query.LedgerEntry
import dev.imagh.pft.money.Paise
import dev.imagh.pft.money.PaiseFormat
import java.time.LocalDate

/**
 * The detail's body under the header, as lazy items: the meter block, the facts, "Past periods", the expenses that
 * count and the History (plan BD11, D4e). Nothing is added until the state holds a detail and the day it was read for.
 */
internal fun LazyListScope.detailBody(
    state: BudgetDetailUiState,
    actions: BudgetDetailActions,
    texts: BudgetTexts,
    words: DetailWords,
) {
    val detail = state.detail ?: return
    val today = state.today ?: return
    item(key = "meter") { MeterBlock(detail, texts) }
    item(key = "facts") {
        val facts = BudgetDetailMapper.facts(detail.budget, detail.progress, state.covers, words)
        Column {
            SectionHeading(stringResource(R.string.budget_detail_details))
            FactsSection(facts.map { it.label to it.value })
        }
    }
    item(key = "past") {
        val rows =
            state.past.map {
                it.toRow(
                    detail.budget,
                    today,
                    texts,
                    words,
                ) { start -> actions.onStep(PeriodStep.Open(start)) }
            }
        PastPeriods(rows)
    }
    item(key = "entries") { Entries(state, detail, today, actions) }
    item(key = "history") { History(state, words) }
    item(key = "end") { Spacer(Modifier.height(PftTheme.spacing.xl)) }
}

/** The meter, the status pill when there is one and the unverified amount in words (only when above zero). */
@Composable
private fun MeterBlock(
    detail: BudgetDetail,
    texts: BudgetTexts,
) {
    val spacing = PftTheme.spacing
    val progress = detail.progress
    val badge = BudgetRowMapper.badge(progress.status, texts)
    val unverified = progress.unverified.takeIf { it > Paise.ZERO }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = spacing.gutter, vertical = spacing.md),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        ProgressMeter(BudgetRowMapper.meter(progress, detail.budget.alertThresholdBps, texts))
        if (badge != null || unverified != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.md),
            ) {
                if (badge != null) StatusChip(badge.label, badge.tone)
                if (unverified != null) {
                    Text(
                        texts.amounts.unverified(PaiseFormat.format(unverified)),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }
}

/** The budget's history, newest first, under its heading, drawn by the shared block; nothing when there is none. */
@Composable
private fun History(
    state: BudgetDetailUiState,
    words: DetailWords,
) {
    val read = state.history ?: return
    val texts = budgetHistoryTexts(words, historyTexts(state.zone).moment)
    val entries = remember(read, texts) { BudgetHistoryMapper.toHistory(read.entries, read.names, texts) }
    if (entries.isEmpty()) return
    Column {
        SectionHeading(stringResource(R.string.budget_detail_history))
        AuditHistoryList(entries)
    }
}

/** The expenses that count: a heading with their number, then the days, or the empty words for this kind of budget. */
@Composable
private fun Entries(
    state: BudgetDetailUiState,
    detail: BudgetDetail,
    today: LocalDate,
    actions: BudgetDetailActions,
) {
    val count = detail.entries.size
    if (count == 0) {
        val manual = detail.budget.countingMode == CountingMode.MANUAL
        EmptyState(
            stringResource(if (manual) R.string.budget_detail_empty_manual else R.string.budget_detail_empty_auto),
        )
        return
    }
    val current =
        detail.progress.period.endInclusive
            .let { it == null || it >= today }
    Column {
        val heading =
            if (current) R.plurals.budget_detail_transactions_now else R.plurals.budget_detail_transactions_past
        SectionHeading(pluralStringResource(heading, count, count))
        val texts = rowTexts()
        val open = actions.onOpenTransaction
        state.days.forEach { day ->
            val rows =
                remember(day, state.names, state.counted, texts, open) {
                    day.entries.map { entry ->
                        val id = (entry as? LedgerEntry.Single)?.transaction?.meta?.id
                        TransactionRowMapper.toModel(
                            entry,
                            state.names,
                            texts,
                            shown = id?.let(state.counted::get),
                            onClick = open?.let { go -> { go(entry.routeId()) } },
                        )
                    }
                }
            DayGroup(day.day, today, rows)
        }
    }
}
