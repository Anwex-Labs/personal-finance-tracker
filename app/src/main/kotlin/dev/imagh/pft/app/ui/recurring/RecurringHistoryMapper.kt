package dev.imagh.pft.app.ui.recurring

import dev.imagh.pft.app.ui.common.HistoryEntry
import dev.imagh.pft.app.ui.common.HistoryNames
import dev.imagh.pft.app.ui.common.HistoryRefs
import dev.imagh.pft.app.ui.common.OLDEST_FIRST
import dev.imagh.pft.app.ui.common.entryOf
import dev.imagh.pft.app.ui.common.ids
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.audit.AuditEntry
import dev.imagh.pft.ledger.audit.AuditSource
import dev.imagh.pft.ledger.audit.FieldChange
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId

/** The audit `entityType` of a rule's own rows. */
private const val RULE = "recurring_rule"

/** The audit `entityType` of a due date's rows. */
private const val OCCURRENCE = "recurring_occurrence"

/** The audit columns this history reads. */
private const val NAME = "name"
private const val AMOUNT = "amount"
private const val ACCOUNT_ID = "account_id"
private const val TO_ACCOUNT_ID = "to_account_id"
private const val CATEGORY_ID = "category_id"
private const val TAG_IDS = "tag_ids"
private const val END_DATE = "end_date"
private const val MAX_COUNT = "max_count"
private const val MODE = "mode"
private const val STATUS = "status"
private const val STATUS_SINCE = "status_since"
private const val DUE_DATE = "due_date"
private const val STATE = "state"

/** The stored values of a rule's status and an occurrence's state. */
private const val ACTIVE = "ACTIVE"
private const val PAUSED = "PAUSED"
private const val CANCELLED = "CANCELLED"
private const val CREATED = "CREATED"
private const val SKIPPED = "SKIPPED"
private const val PENDING = "PENDING"

/**
 * How long after a resume's own row a skipped date may be written and still count as the resume's work. A resume
 * writes the dates it skips in the same transaction, a few milliseconds apart; a user's own skip of a fresh date is
 * the same shape of row, so only its distance in time tells them apart.
 */
private const val RESUME_FOLD_SECONDS = 5L
private val RESUME_FOLD_WINDOW: Duration = Duration.ofSeconds(RESUME_FOLD_SECONDS)

/**
 * Turns the audit rows of one recurring rule and its occurrences into labelled history (slice E E4e, plan ED18): a
 * pure function of the rows, the resolved names and the words, so it needs no database and no resources. It mirrors
 * [dev.imagh.pft.app.ui.budgets.BudgetHistoryMapper].
 *
 * - **Entries.** One per audit row, **newest first** (sorted by time and then by entry id, so the order never depends
 *   on how the rows were handed in). A rule row is "Created" (with what it was created with), "Edited" (a line for
 *   each field that changed, in a fixed order), "Paused", "Cancelled", "Resumed", "Deleted" or "Restored". A due
 *   date's row is one line naming the date and what became of it: "1 Dec: added automatically" (the engine),
 *   "1 Nov: you confirmed", "1 Oct: skipped" or "1 Sep: waiting for you". An update that changes nothing the user
 *   can see is **not an entry**, and neither is a row of any other kind.
 * - **The date.** A date's own row holds only what changed, so the mapper remembers each date from the row that
 *   created it; a row whose creation is missing reads the date as unknown.
 * - **Resume.** The dates a resume recorded as skipped are rows of their own, written in the same transaction right
 *   after the rule's status row. They fold into it ("Resumed · 2 dates skipped"): a skipped date created by the
 *   user, on the same device, within [RESUME_FOLD_WINDOW] of the resume and with nothing else in between. Any other
 *   skip stands as its own entry.
 * - **Names, never ids.** An account, category, tag, user or device with no name in [HistoryNames] reads as the
 *   unknown word, so no raw id, number or date is ever drawn.
 *
 * Nothing is logged.
 */
internal object RecurringHistoryMapper {
    /**
     * Every record [entries] point at, so the caller reads their names (and nothing more): the accounts, categories
     * and tags on the old and new side of each change (deleted ones included), and the users and devices.
     */
    fun referencedIds(entries: List<AuditEntry>): HistoryRefs {
        fun idsOf(vararg columns: String): Set<String> =
            entries
                .flatMap { entry -> columns.mapNotNull(entry.changes::get) }
                .flatMap { change -> listOfNotNull(change.old, change.new) }
                .flatMap(::ids)
                .toSet()
        return HistoryRefs(
            accounts = idsOf(ACCOUNT_ID, TO_ACCOUNT_ID),
            categories = idsOf(CATEGORY_ID),
            tags = idsOf(TAG_IDS),
            users = entries.map { it.userId }.toSet(),
            devices = entries.map { it.deviceId }.toSet(),
        )
    }

    /**
     * The history of [entries], newest first.
     *
     * @param entries the audit rows of the rule and its occurrences, in any order.
     * @param names the names the rows point at.
     * @param texts the words.
     * @param zone the zone the resume's day is read in (the zone the resume was made in).
     */
    fun toHistory(
        entries: List<AuditEntry>,
        names: HistoryNames,
        texts: RecurringHistoryTexts,
        zone: ZoneId,
    ): List<HistoryEntry> {
        val ordered = entries.sortedWith(OLDEST_FIRST)
        val render = Rendering(names, texts)
        val history = mutableListOf<HistoryEntry>()
        var next = 0
        while (next < ordered.size) {
            val row = ordered[next++]
            var skipped = 0
            if (row.isResume()) {
                val gap = row.resumeGap(zone)
                while (next < ordered.size && ordered[next].isSkippedWith(row, gap)) {
                    render.remember(ordered[next++])
                    skipped++
                }
            }
            render.entry(row, skipped)?.let(history::add)
        }
        return history.asReversed()
    }
}

/** A history entry before its byline and time: the title and the change lines. */
private typealias Shown = Pair<String, List<String>>

/** Whether this row makes a rule active again: an UPDATE of the rule whose status becomes ACTIVE. */
private fun AuditEntry.isResume(): Boolean =
    entityType == RULE && action == AuditAction.UPDATE && changes[STATUS]?.new == ACTIVE

/** A stored `yyyy-MM-dd` day, or null when it is missing or is not one. */
private fun String?.asDate(): LocalDate? = this?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

/**
 * The due dates this resume row can have skipped: strictly after the day the rule had stopped (its `status_since`
 * before the change) and strictly before the day it resumed in [zone], as `RecurringService.resume` writes them. Null
 * when the row does not say when the rule stopped, so nothing is claimed for it.
 */
private fun AuditEntry.resumeGap(zone: ZoneId): ClosedRange<LocalDate>? {
    val stopped = changes[STATUS_SINCE]?.old.asDate() ?: return null
    val first = stopped.plusDays(1)
    val last = at.atZone(zone).toLocalDate().minusDays(1)
    return first..last
}

/**
 * Whether this row is a date skipped by the resume [resume] itself: see [RESUME_FOLD_WINDOW]. A user's own skip is the
 * same shape of row, so the date must also lie in the resume's [gap]: every date there already has a row once the
 * resume is done, so the user cannot skip a fresh one inside it.
 */
private fun AuditEntry.isSkippedWith(
    resume: AuditEntry,
    gap: ClosedRange<LocalDate>?,
): Boolean =
    gap != null &&
        entityType == OCCURRENCE &&
        action == AuditAction.CREATE &&
        changes[STATE]?.new == SKIPPED &&
        source == AuditSource.MANUAL &&
        userId == resume.userId &&
        deviceId == resume.deviceId &&
        !at.isAfter(resume.at.plus(RESUME_FOLD_WINDOW)) &&
        changes[DUE_DATE]?.new.asDate()?.let { it in gap } == true

/**
 * One run of [RecurringHistoryMapper.toHistory]: it remembers each date's due date from the row that created it
 * (rows are read oldest first), so a later row that holds only what changed can still name the date.
 */
private class Rendering(
    private val names: HistoryNames,
    private val texts: RecurringHistoryTexts,
) {
    private val values = RecurringValueRendering(names, texts)

    /** Each date's due date as its creating row stored it, by occurrence id. */
    private val dueDates = mutableMapOf<String, String?>()

    /** Remembers the due date of [row], a date the resume skipped and the history folds into its own row. */
    fun remember(row: AuditEntry) {
        if (row.entityType == OCCURRENCE && row.action == AuditAction.CREATE) {
            dueDates[row.entityId] = row.changes[DUE_DATE]?.new
        }
    }

    /** [skipped] is the number of dates a resume row recorded as skipped; it is zero for any other row. */
    fun entry(
        row: AuditEntry,
        skipped: Int,
    ): HistoryEntry? {
        val shown =
            when (row.entityType) {
                RULE -> rule(row, skipped)
                OCCURRENCE -> occurrence(row)
                else -> null
            }
        return shown?.let { (title, changes) -> names.entryOf(row, title, changes, texts.moment, values.unknown) }
    }

    private fun rule(
        row: AuditEntry,
        skipped: Int,
    ): Shown? =
        when (row.action) {
            AuditAction.CREATE -> created(row)
            AuditAction.UPDATE -> updated(row, skipped)
            AuditAction.DELETE -> Shown(texts.titles.deleted, emptyList())
            AuditAction.RESTORE -> Shown(texts.titles.restored, emptyList())
            AuditAction.ARCHIVE, AuditAction.UNARCHIVE -> null // A rule is never archived.
        }

    /** "Created", with the name, the amount, the accounts, the category and the tags it was created with. */
    private fun created(row: AuditEntry): Shown {
        val label = texts.labels
        val phrase = texts.phrases

        fun fact(
            column: String,
            name: String,
            value: (String?) -> String,
        ): String? = row.changes[column]?.new?.let { phrase.fact(name, value(it)) }
        val lines =
            listOfNotNull(
                fact(NAME, label.name, values::text),
                fact(AMOUNT, label.amount, values::money),
                fact(ACCOUNT_ID, label.account, values::account),
                fact(TO_ACCOUNT_ID, label.toAccount, values::account),
                fact(CATEGORY_ID, label.category, values::category),
                fact(TAG_IDS, label.other.tags, values::tags),
            )
        return Shown(texts.titles.created, lines)
    }

    /** A status change has its own title (its edit lines, if any, still follow); any other update is "Edited". */
    private fun updated(
        row: AuditEntry,
        skipped: Int,
    ): Shown? {
        val lines = editLines(row)
        val status =
            row.changes[STATUS] ?: return lines.takeIf { it.isNotEmpty() }?.let { Shown(texts.titles.edited, it) }
        val title =
            when (status.new) {
                PAUSED -> texts.titles.status.paused
                CANCELLED -> texts.titles.status.cancelled
                ACTIVE -> if (skipped > 0) texts.titles.status.resumedSkipping(skipped) else texts.titles.status.resumed
                else -> null
            }
        return if (title != null) {
            Shown(title, lines)
        } else {
            Shown(texts.titles.edited, listOf(texts.phrases.fact(texts.labels.other.status, values.unknown)) + lines)
        }
    }

    /** A line for each changed field, in a fixed order whatever order the row holds them. */
    private fun editLines(row: AuditEntry): List<String> {
        val label = texts.labels

        fun line(
            column: String,
            name: String,
            value: (String?) -> String,
        ): String? = row.changes[column]?.let { texts.phrases.change(name, value(it.old), value(it.new)) }
        return listOfNotNull(
            line(NAME, label.name, values::text),
            line(AMOUNT, label.amount, values::money),
            line(ACCOUNT_ID, label.account, values::account),
            line(TO_ACCOUNT_ID, label.toAccount, values::account),
            line(CATEGORY_ID, label.category, values::category),
            line(TAG_IDS, label.other.tags, values::tags),
            line(END_DATE, label.other.endsOn, values::endDate),
            line(MAX_COUNT, label.other.dateCount, values::count),
            line(MODE, label.other.mode, values::mode),
        )
    }

    /** One line: the date and what became of it. A date's update that moves its state is read against its creation. */
    private fun occurrence(row: AuditEntry): Shown? {
        remember(row)
        val moved: FieldChange? = row.changes[STATE]
        val shows = row.action == AuditAction.CREATE || (row.action == AuditAction.UPDATE && moved != null)
        if (!shows) return null
        val day = values.dueDay(dueDates[row.entityId])
        return Shown(texts.phrases.dated(day, outcome(moved?.new, row.source)), emptyList())
    }

    /** What became of the date: its new [state] and who wrote it ([source]) decide the words. */
    private fun outcome(
        state: String?,
        source: AuditSource,
    ): String {
        val words = texts.outcomes
        return when (state) {
            CREATED ->
                when (source) {
                    AuditSource.RECURRING -> words.addedAutomatically
                    AuditSource.MANUAL -> words.confirmed
                    AuditSource.SYSTEM -> values.unknown
                }
            SKIPPED -> words.skipped
            PENDING -> words.waiting
            else -> values.unknown
        }
    }
}
