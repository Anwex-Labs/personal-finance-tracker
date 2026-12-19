package dev.imagh.pft.app.ui.recurring

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.imagh.pft.R
import dev.imagh.pft.app.ui.common.AuditHistoryList
import dev.imagh.pft.app.ui.common.FactsSection
import dev.imagh.pft.app.ui.common.GroupedSection
import dev.imagh.pft.app.ui.common.RowBadge
import dev.imagh.pft.app.ui.common.StatusChip
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.transactions.SectionHeading
import dev.imagh.pft.app.ui.transactions.historyTexts
import java.time.ZoneId

/**
 * The detail's body under the header, as lazy items: the status chips, what needs attention, the facts, the Dates and,
 * last, the History. [working] disables the next date's two buttons while an action is in flight. [history] is the
 * audit rows behind the History (none draws no section) and [zone] is the zone its times are shown in.
 */
internal fun LazyListScope.detailBody(
    model: RecurringDetailModel,
    working: Boolean,
    actions: RecurringDetailActions,
    history: RecurringHistoryRead?,
    zone: ZoneId,
) {
    item(key = "chips") { StatusChips(model.chips) }
    model.attention?.let { item(key = "attention") { Notice(it) } }
    item(key = "facts") { FactsSection(model.facts.map { it.label to it.value }) }
    if (model.next != null || model.dates.isNotEmpty()) {
        item(key = "dates") { Dates(model, working, actions) }
    }
    item(key = "history") { History(history, zone) }
    item(key = "end") { Spacer(Modifier.height(PftTheme.spacing.xl)) }
}

/** The rule's history, newest first, under its heading, drawn by the shared block; nothing when there is none. */
@Composable
private fun History(
    read: RecurringHistoryRead?,
    zone: ZoneId,
) {
    if (read == null) return
    val texts = recurringHistoryTexts(historyTexts(zone).moment)
    val entries =
        remember(read, texts, zone) { RecurringHistoryMapper.toHistory(read.entries, read.names, texts, zone) }
    if (entries.isEmpty()) return
    Column {
        SectionHeading(stringResource(R.string.recurring_detail_history))
        AuditHistoryList(entries)
    }
}

/**
 * The status in words: each chip has its text, so the status never rests on colour. Named consumers: the rule detail
 * and the loan detail.
 */
@Composable
internal fun StatusChips(chips: List<RowBadge>) {
    val spacing = PftTheme.spacing
    Row(
        Modifier.fillMaxWidth().padding(horizontal = spacing.gutter, vertical = spacing.md),
        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        chips.forEach { StatusChip(it.label, it.tone) }
    }
}

/** "Dates": the next date with its two buttons, then the newest dates, one grouped island. */
@Composable
private fun Dates(
    model: RecurringDetailModel,
    working: Boolean,
    actions: RecurringDetailActions,
) {
    Column {
        SectionHeading(stringResource(R.string.recurring_dates_header))
        GroupedSection {
            model.next?.let { next -> row { NextDateRow(next.text, working) { actions.onOpenSheet(next.dueDate) } } }
            model.dates.forEach { date ->
                row(onClick = rowAction(date.target, actions)) { DateText(date.text) }
            }
        }
    }
}

/** What tapping a date row does: its transaction, its sheet, or nothing (the row is then not clickable). */
private fun rowAction(
    target: DateTarget,
    actions: RecurringDetailActions,
): (() -> Unit)? =
    when (target) {
        DateTarget.None -> null
        is DateTarget.OpenTransaction -> ({ actions.onOpenTransaction(target.id) })
        is DateTarget.OpenSheet -> ({ actions.onOpenSheet(target.dueDate) })
    }

@Composable
private fun DateText(text: String) {
    val spacing = PftTheme.spacing
    Text(
        text,
        Modifier.fillMaxWidth().padding(horizontal = spacing.lg, vertical = spacing.md),
        color = MaterialTheme.colorScheme.onSurface,
        style = MaterialTheme.typography.bodyLarge,
    )
}

/**
 * The next upcoming date, "Next due 1 Jan" (or a loan's "Next EMI Jan 5, 2027"), with **Skip** and **Confirm early**
 * under it. The buttons sit under the words (not beside them) so large text never squeezes either, and each is at
 * least 48dp tall. Both open the confirm sheet through [onOpen]: the sheet is where the date is confirmed or skipped.
 * Named consumers: the rule detail and the loan detail.
 *
 * @param text the words of the date, already in the locale.
 * @param working an action is in flight: both buttons are off.
 * @param onOpen opens the confirm sheet for this date.
 */
@Composable
internal fun NextDateRow(
    text: String,
    working: Boolean,
    onOpen: () -> Unit,
) {
    val spacing = PftTheme.spacing
    Column(
        Modifier.fillMaxWidth().padding(horizontal = spacing.lg, vertical = spacing.md),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        Text(text, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyLarge)
        // Equal height: at large text "Confirm early" wraps, and Skip grows to match it.
        Row(
            Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            val buttonModifier = Modifier.weight(1f).fillMaxHeight().heightIn(min = BUTTON_MIN_HEIGHT)
            OutlinedButton(onOpen, buttonModifier, enabled = !working) { Text(stringResource(R.string.recurring_skip)) }
            Button(
                onOpen,
                buttonModifier,
                enabled = !working,
            ) { Text(stringResource(R.string.recurring_confirm_early)) }
        }
    }
}
