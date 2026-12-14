package dev.imagh.pft.app.ui.budgets

import dev.imagh.pft.app.ui.common.HistoryEntry
import dev.imagh.pft.app.ui.common.HistoryNames
import dev.imagh.pft.app.ui.common.HistoryRefs
import dev.imagh.pft.app.ui.common.OLDEST_FIRST
import dev.imagh.pft.app.ui.common.entryOf
import dev.imagh.pft.app.ui.common.ids
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.audit.AuditEntry
import java.time.DateTimeException
import java.time.LocalDate

/** The audit `entityType` of a budget's own rows. */
private const val BUDGET = "budget"

/** The audit `entityType` of a limit revision's rows. */
private const val REVISION = "budget_revision"

/** The audit columns this history reads. */
private const val NAME = "name"
private const val PERIOD_TYPE = "period_type"
private const val COUNTING_MODE = "counting_mode"
private const val ALERT = "alert_threshold_bps"
private const val LIMIT = "limit_amount"
private const val EFFECTIVE_FROM = "effective_from"

/** The stored values of a counting mode. */
private const val MANUAL = "MANUAL"
private const val AUTO = "AUTO"

/** The columns that, changed, change what a budget covers. */
private val SCOPE_COLUMNS = listOf(SCOPE_KIND, CATEGORY_IDS, TAG_IDS)

/**
 * Turns the audit rows of one budget and its limit revisions into labelled history (slice D D4e): a pure function of
 * the rows, the resolved names and the words, so it needs no database and no resources. It mirrors
 * [dev.imagh.pft.app.ui.transactions.TransactionHistoryMapper].
 *
 * - **Entries.** One per audit row, **newest first** (sorted by time and then by entry id, so the order never
 *   depends on how the rows were handed in). A budget row is "Created" (with what it was created with),
 *   "Edited" (a line for the name, what it covers and the alert, in that order), "Archived", "Unarchived",
 *   "Deleted" or "Restored". A revision row is "Edited" with a limit line. An update that changes nothing the user
 *   can see is **not an entry**.
 * - **The limit.** The first revision is part of the creation: its row is not an entry and its limit is a line of
 *   "Created". A later revision (a new limit from a later period) reads "Limit before → limit from 1 Dec", where
 *   "before" is the limit of the revision effective just before it; an update of a revision reads its own old and
 *   new limit. Only a **repeating** budget says "from <day>": a fixed-dates or no-end budget has one period, so a
 *   new limit replaces the old one and no day is claimed. A budget whose type is not known claims no day either.
 * - **What it covers.** Read against the scope the budget had: the mapper follows the budget's columns through its
 *   rows, so a change of only some of them still names the whole scope before and after.
 * - **Names, never ids.** A category, tag, user or device with no name in [HistoryNames] reads as the unknown word,
 *   so no raw id, number or date is ever drawn.
 *
 * Nothing is logged.
 */
internal object BudgetHistoryMapper {
    /**
     * Every record [entries] point at, so the caller reads their names (and nothing more): the categories and tags
     * on the old and new side of each change (deleted ones included), and the users and devices.
     */
    fun referencedIds(entries: List<AuditEntry>): HistoryRefs {
        fun idsOf(key: String): Set<String> =
            entries
                .flatMap { entry -> entry.changes[key]?.let { listOfNotNull(it.old, it.new) }.orEmpty() }
                .flatMap(::ids)
                .toSet()
        return HistoryRefs(
            accounts = emptySet(),
            categories = idsOf(CATEGORY_IDS),
            tags = idsOf(TAG_IDS),
            users = entries.map { it.userId }.toSet(),
            devices = entries.map { it.deviceId }.toSet(),
        )
    }

    /**
     * The history of [entries], newest first.
     *
     * @param entries the audit rows of the budget and its revisions, in any order.
     * @param names the names the rows point at.
     * @param texts the words.
     */
    fun toHistory(
        entries: List<AuditEntry>,
        names: HistoryNames,
        texts: BudgetHistoryTexts,
    ): List<HistoryEntry> {
        val ordered = entries.sortedWith(OLDEST_FIRST)
        val firstRevision = ordered.firstOrNull { it.entityType == REVISION && it.action == AuditAction.CREATE }
        val render = Rendering(names, texts, firstRevision)
        return ordered.mapNotNull(render::entry).asReversed()
    }
}

/** A history entry before its byline and time: the title and the change lines. */
private typealias Shown = Pair<String, List<String>>

/** The limit of one revision as the rows so far set it: the day it applies from (null if unreadable) and its amount. */
private data class Limit(
    val from: LocalDate?,
    val amount: String?,
)

/**
 * One run of [BudgetHistoryMapper.toHistory]: it follows the budget's columns and each revision's limit through the
 * rows (oldest first), so a row that holds only what changed can still be read against what came before it.
 *
 * @param firstRevision the creating row of the earliest revision: part of the budget's creation, not an entry.
 */
private class Rendering(
    private val names: HistoryNames,
    private val texts: BudgetHistoryTexts,
    private val firstRevision: AuditEntry?,
) {
    private val values = BudgetValueRendering(names, texts)

    /** The budget's columns as the rows so far left them. */
    private val state = mutableMapOf<String, String?>()

    /** Each revision's limit as the rows so far left it, by revision id. */
    private val limits = mutableMapOf<String, Limit>()

    fun entry(row: AuditEntry): HistoryEntry? {
        val shown =
            when (row.entityType) {
                BUDGET -> budget(row)
                REVISION -> revision(row)
                else -> null
            }
        return shown?.let { (title, changes) ->
            names.entryOf(row, title, changes, texts.moment, texts.values.unknown)
        }
    }

    private fun budget(row: AuditEntry): Shown? =
        when (row.action) {
            AuditAction.CREATE -> created(row)
            AuditAction.UPDATE -> edited(row)
            AuditAction.ARCHIVE -> Shown(texts.titles.archived, emptyList())
            AuditAction.UNARCHIVE -> Shown(texts.titles.unarchived, emptyList())
            AuditAction.DELETE -> Shown(texts.titles.deleted, emptyList())
            AuditAction.RESTORE -> Shown(texts.titles.restored, emptyList())
        }

    /** "Created", with the name, the period, the limit of the first revision, what it counts and the alert. */
    private fun created(row: AuditEntry): Shown {
        row.changes.forEach { (column, change) -> state[column] = change.new }
        val phrase = texts.phrases
        val label = texts.labels
        val lines =
            listOfNotNull(
                row.newValue(NAME)?.let { phrase.fact(label.name, it) },
                row.changes[PERIOD_TYPE]?.let { phrase.fact(label.period, values.period(it.new)) },
                firstRevision?.let { phrase.fact(label.limit, values.money(it.newValue(LIMIT))) },
                counting(row),
                row.changes[ALERT]?.let { phrase.fact(label.alertAt, values.alert(it.new)) },
            )
        return Shown(texts.titles.created, lines)
    }

    /** What the budget counts: its scope for an automatic budget, a fixed phrase for a manual one. */
    private fun counting(row: AuditEntry): String? {
        val mode = row.changes[COUNTING_MODE] ?: return null
        val phrase = texts.phrases
        val label = texts.labels
        return when (mode.new) {
            MANUAL -> phrase.fact(label.counts, texts.values.manualCounts)
            AUTO -> phrase.fact(label.covers, values.scope(state))
            else -> phrase.fact(label.counts, texts.values.unknown)
        }
    }

    /** "Edited", with a line for the name, then what it covers, then the alert; null if none of them changed. */
    private fun edited(row: AuditEntry): Shown? {
        val before = state + row.changes.mapValues { it.value.old }
        row.changes.forEach { (column, change) -> state[column] = change.new }
        val phrase = texts.phrases
        val label = texts.labels
        val lines =
            listOfNotNull(
                row.changes[NAME]?.let { phrase.change(label.name, values.text(it.old), values.text(it.new)) },
                if (SCOPE_COLUMNS.any(row.changes::containsKey)) {
                    phrase.change(label.covers, values.scope(before), values.scope(state))
                } else {
                    null
                },
                row.changes[ALERT]?.let { phrase.change(label.alertAt, values.alert(it.old), values.alert(it.new)) },
            )
        return lines.takeIf { it.isNotEmpty() }?.let { Shown(texts.titles.edited, it) }
    }

    private fun revision(row: AuditEntry): Shown? =
        when (row.action) {
            AuditAction.CREATE -> revisionCreated(row)
            AuditAction.UPDATE -> revisionEdited(row)
            else -> null // A revision is never archived, deleted or restored.
        }

    private fun revisionCreated(row: AuditEntry): Shown? {
        val from = dayOrNull(row.newValue(EFFECTIVE_FROM))
        val amount = row.newValue(LIMIT)
        val before = limits.values.limitBefore(from)
        limits[row.entityId] = Limit(from, amount)
        if (row.id == firstRevision?.id) return null
        val line =
            if (before == null) {
                texts.phrases.fact(texts.labels.limit, values.money(amount))
            } else {
                texts.phrases.change(texts.labels.limit, values.money(before), values.money(amount))
            }
        return Shown(texts.titles.edited, listOf(withFrom(line, from)))
    }

    private fun revisionEdited(row: AuditEntry): Shown? {
        val change = row.changes[LIMIT] ?: return null
        val from = limits[row.entityId]?.from
        limits[row.entityId] = Limit(from, change.new)
        val line = texts.phrases.change(texts.labels.limit, values.money(change.old), values.money(change.new))
        return Shown(texts.titles.edited, listOf(withFrom(line, from)))
    }

    /** [line] with "from <day>" when the budget repeats and [from] is a day; otherwise [line] as it is. */
    private fun withFrom(
        line: String,
        from: LocalDate?,
    ): String {
        val repeats = PeriodType.entries.firstOrNull { it.name == state[PERIOD_TYPE] }?.repeats == true
        return if (repeats && from != null) texts.phrases.limitFrom(line, texts.values.day(from)) else line
    }
}

private fun AuditEntry.newValue(column: String): String? = changes[column]?.new

/** The limit of the revision effective just before [from], or null if there is none (or [from] is unknown). */
private fun Collection<Limit>.limitBefore(from: LocalDate?): String? =
    from?.let { day ->
        mapNotNull { limit -> limit.from?.takeIf { it < day }?.let { it to limit.amount } }
            .maxByOrNull { it.first }
            ?.second
    }

private fun dayOrNull(raw: String?): LocalDate? =
    try {
        raw?.let(LocalDate::parse)
    } catch (_: DateTimeException) {
        // Stored text is untrusted like any input: a day that does not read is left out, never shown raw.
        null
    }
