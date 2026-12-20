package dev.imagh.pft.app.ui.loans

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
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import dev.imagh.pft.R
import dev.imagh.pft.app.ui.common.AuditHistoryList
import dev.imagh.pft.app.ui.common.FactsSection
import dev.imagh.pft.app.ui.common.GroupedSection
import dev.imagh.pft.app.ui.common.GroupedSectionScope
import dev.imagh.pft.app.ui.common.ProgressMeter
import dev.imagh.pft.app.ui.common.TransactionRow
import dev.imagh.pft.app.ui.recurring.NextDateRow
import dev.imagh.pft.app.ui.recurring.StatusChips
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.transactions.ActionText
import dev.imagh.pft.app.ui.transactions.NameLookups
import dev.imagh.pft.app.ui.transactions.SectionHeading
import dev.imagh.pft.app.ui.transactions.TransactionRowMapper
import dev.imagh.pft.app.ui.transactions.historyTexts
import dev.imagh.pft.app.ui.transactions.rowTexts
import dev.imagh.pft.ledger.query.LedgerEntry
import java.time.ZoneId

/**
 * The detail's body under the header, as lazy items: the status chips, how far the loan has got, the Next EMI (or
 * "Set up EMI schedule"), the "Close loan" prompt of an all-paid loan, the facts, the EMIs, the purchase converted
 * into the loan and, last, the History. [working] switches the buttons off while an action is in flight; [read] has
 * the names a row points at and the audit rows behind the History (none draws no section) and [zone] is the zone the
 * History's times are shown in.
 */
internal fun LazyListScope.loanDetailBody(
    model: LoanDetailModel,
    read: LoanDetailRead,
    zone: ZoneId,
    working: Boolean,
    actions: LoanDetailActions,
) {
    if (model.chips.isNotEmpty()) item(key = "chips") { StatusChips(model.chips) }
    item(key = "progress") { Progress(model) }
    model.next?.let { next ->
        item(key = "next") { Island { row { NextDateRow(next.text, working) { actions.onOpenSheet(next.dueDate) } } } }
    }
    if (model.setUpSchedule) item(key = "setup") { Island { setUpRow(working, actions) } }
    if (model.menu.suggestClose) item(key = "close") { Island { closeRow(working, actions) } }
    item(key = "facts") {
        Column(Modifier.padding(top = PftTheme.spacing.lg)) { FactsSection(model.facts.map { it.label to it.value }) }
    }
    if (model.emis.isNotEmpty()) {
        item(key = "emis") { Entries(R.string.loan_detail_emis_header, model.emis, read.names, actions, model.earlier) }
    }
    if (model.converted.isNotEmpty()) {
        item(
            key = "converted",
        ) { Entries(R.string.loan_detail_converted_header, model.converted, read.names, actions, null) }
    }
    item(key = "history") { History(read.history, zone) }
    item(key = "end") { Spacer(Modifier.height(PftTheme.spacing.xl)) }
}

/** The loan's history, newest first, under its heading, drawn by the shared block; nothing when there is none. */
@Composable
private fun History(
    read: LoanHistoryRead?,
    zone: ZoneId,
) {
    if (read == null) return
    val words = rememberLoanDetailWords()
    val moment = historyTexts(zone).moment
    val texts = loanHistoryTexts(words, moment)
    val entries = remember(read, texts) { LoanHistoryMapper.toHistory(read.entries, read.names, texts) }
    if (entries.isEmpty()) return
    Column {
        SectionHeading(stringResource(R.string.loan_detail_history))
        AuditHistoryList(entries)
    }
}

/** A grouped island with room above it. */
@Composable
private fun Island(rows: GroupedSectionScope.() -> Unit) {
    GroupedSection(Modifier.padding(top = PftTheme.spacing.lg), rows)
}

/** "Set up EMI schedule": a row that opens the loan form for the schedule. Off while an action is in flight. */
private fun GroupedSectionScope.setUpRow(
    working: Boolean,
    actions: LoanDetailActions,
) {
    row(onClick = { actions.onEdit(true) }.takeUnless { working }) {
        ActionText(stringResource(R.string.loan_set_up_schedule))
    }
}

/** "Close loan" for a loan whose EMIs are all paid: nothing closes it by itself. Off while an action is in flight. */
private fun GroupedSectionScope.closeRow(
    working: Boolean,
    actions: LoanDetailActions,
) {
    row(onClick = { actions.onAction(LoanAction.Close) }.takeUnless { working }) {
        ActionText(stringResource(R.string.loan_action_close))
    }
}

/**
 * How far the loan has got: the meter (none without a tenure), the progress line and the EMIs paid before tracking.
 * One merged node, so a screen reader says the meter and the line together, once.
 */
@Composable
private fun Progress(model: LoanDetailModel) {
    val spacing = PftTheme.spacing
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.gutter + spacing.xs, vertical = spacing.md)
            .semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        model.meter?.let { ProgressMeter(it) }
        Text(model.progress, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium)
        model.beforeTracking?.let {
            Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/**
 * A heading over the transactions of [entries], newest first as given, each a row that opens its detail, and under
 * them [earlier] ("and 12 earlier") as plain text when there are older ones not listed.
 */
@Composable
private fun Entries(
    heading: Int,
    entries: List<LedgerEntry.Single>,
    names: NameLookups,
    actions: LoanDetailActions,
    earlier: String?,
) {
    val texts = rowTexts()
    val open = actions.onOpenTransaction
    val rows =
        remember(entries, names, texts, open) {
            entries.map { entry ->
                TransactionRowMapper.toModel(entry, names, texts, onClick = { open(entry.transaction.meta.id) })
            }
        }
    Column {
        SectionHeading(stringResource(heading))
        GroupedSection {
            rows.forEach { model -> row { TransactionRow(model) } }
            earlier?.let { row { EarlierText(it) } }
        }
    }
}

@Composable
private fun EarlierText(text: String) {
    val spacing = PftTheme.spacing
    Text(
        text,
        Modifier.fillMaxWidth().padding(horizontal = spacing.lg, vertical = spacing.md),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
    )
}
