package dev.imagh.pft.app.ui.transactions

import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.query.LedgerEntry
import dev.imagh.pft.ledger.query.Totals
import dev.imagh.pft.ledger.query.TransactionFilter
import dev.imagh.pft.money.Paise
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * One day's entries in a list of entries: the Transactions tab and Home's recent list.
 *
 * @property day the calendar day in the clock's zone.
 * @property entries the day's entries in core's order (newest first).
 * @property net the day's income minus expense (a transfer counts in neither); negative when more went out
 *   than came in, shown with [dev.imagh.pft.app.ui.common.MoneySemantic.Net]. Home draws no day total.
 */
internal data class DayEntries(
    val day: LocalDate,
    val entries: List<LedgerEntry>,
    val net: Paise,
)

/**
 * These entries (already in core's display order, newest first) grouped by the day they happened on in [zone];
 * days come in the order their first entry does, so they are newest first too. A day's net is core's own
 * [Totals.of] over that day's entries, with no filter, so it is only the whole day's net when the list holds
 * all of the day's entries (a month page does; Home's recent list may cut a day, and draws no total).
 *
 * With a [filter] the day's net is core's `Totals.of` under that filter, so under a category or tag filter it counts
 * only the matching lines (with [categoryScope], the chosen categories and their children), like the banner.
 */
internal fun List<LedgerEntry>.groupedByDay(
    zone: ZoneId,
    filter: TransactionFilter = TransactionFilter(),
    categoryScope: Set<CategoryId> = emptySet(),
): List<DayEntries> =
    groupBy { it.occurredAt().atZone(zone).toLocalDate() }
        .map { (day, ofDay) ->
            DayEntries(day, ofDay, Totals.of(ofDay, filter, categoryScope).net)
        }

/** When this entry happened: the transaction's time, or a transfer's outgoing leg's. */
internal fun LedgerEntry.occurredAt(): Instant =
    when (this) {
        is LedgerEntry.Single -> transaction.occurredAt
        is LedgerEntry.Transfer -> outgoing.occurredAt
    }
