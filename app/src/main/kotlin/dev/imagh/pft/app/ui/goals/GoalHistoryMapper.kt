package dev.imagh.pft.app.ui.goals

import dev.imagh.pft.app.ui.common.HistoryEntry
import dev.imagh.pft.app.ui.common.HistoryNames
import dev.imagh.pft.app.ui.common.HistoryRefs
import dev.imagh.pft.app.ui.common.OLDEST_FIRST
import dev.imagh.pft.app.ui.common.entryOf
import dev.imagh.pft.app.ui.common.moneyText
import dev.imagh.pft.app.ui.common.storedDayOrNull
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.audit.AuditEntry

/** The audit `entityType` of a goal's rows (`Goal.auditType`). */
private const val GOAL = "goal"

/** The audit columns this history reads (`Goal.auditFields`). */
private const val NAME = "name"
private const val TARGET_AMOUNT = "target_amount"
private const val TARGET_DATE = "target_date"
private const val SAVED_BEFORE_TRACKING = "saved_before_tracking"

/**
 * Turns the audit rows of one goal into labelled history (slice G5d, plan GD8): a pure function of the rows, the
 * resolved names and the words, so it needs no database and no resources. It mirrors the loan and budget history
 * mappers.
 *
 * - **Entries.** One per audit row of the goal, **newest first** (sorted by time and then by entry id, so the order
 *   never depends on how the rows were handed in). A row is "Created" (the target, the target date when one was set,
 *   the amount already saved when it was not zero), "Edited" (a line for each of the name, the target, the target
 *   date and the amount already saved that changed, in that order), "Archived", "Unarchived", "Deleted" or
 *   "Restored". An update that changes nothing the user can see is **not an entry**.
 * - **Contributions** are not here: a link is a column of the transaction, so it reads in that transaction's history.
 * - **Never raw.** An amount, a day or a missing name that does not read is the unknown word, so no raw stored text
 *   and no column name is ever drawn. A target date that was cleared reads "removed"; one that was added reads from
 *   the none word.
 * - **Names, never ids.** A user or device with no name in [HistoryNames] reads as the unknown word.
 *
 * Nothing is logged.
 */
internal object GoalHistoryMapper {
    /**
     * Every record [entries] point at, so the caller reads their names (and nothing more): the users and devices
     * only, a goal's rows naming no account, category or tag.
     */
    fun referencedIds(entries: List<AuditEntry>): HistoryRefs =
        HistoryRefs(
            accounts = emptySet(),
            categories = emptySet(),
            tags = emptySet(),
            users = entries.map { it.userId }.toSet(),
            devices = entries.map { it.deviceId }.toSet(),
        )

    /**
     * The history of [entries], newest first.
     *
     * @param entries the audit rows of the goal, in any order; rows of any other kind of record are ignored.
     * @param names the names the rows point at.
     * @param texts the words.
     */
    fun toHistory(
        entries: List<AuditEntry>,
        names: HistoryNames,
        texts: GoalHistoryTexts,
    ): List<HistoryEntry> {
        val rendering = GoalRendering(texts)
        return entries
            .filter { it.entityType == GOAL }
            .sortedWith(OLDEST_FIRST)
            .mapNotNull { row ->
                rendering.shown(row)?.let { (title, lines) ->
                    names.entryOf(row, title, lines, texts.moment, texts.values.unknown)
                }
            }.asReversed()
    }
}

/** A history entry before its byline and time: the title and the change lines. */
private typealias Shown = Pair<String, List<String>>

/** The lines and titles of goal rows, over [texts]. */
private class GoalRendering(
    private val texts: GoalHistoryTexts,
) {
    private val unknown get() = texts.values.unknown

    fun shown(row: AuditEntry): Shown? =
        when (row.action) {
            AuditAction.CREATE -> Shown(texts.titles.created, createdLines(row))
            AuditAction.UPDATE -> editedLines(row).takeIf { it.isNotEmpty() }?.let { Shown(texts.titles.edited, it) }
            AuditAction.ARCHIVE -> Shown(texts.titles.archived, emptyList())
            AuditAction.UNARCHIVE -> Shown(texts.titles.unarchived, emptyList())
            AuditAction.DELETE -> Shown(texts.titles.deleted, emptyList())
            AuditAction.RESTORE -> Shown(texts.titles.restored, emptyList())
        }

    /** The target, then the date if one was set, then the amount already saved if there was any. */
    private fun createdLines(row: AuditEntry): List<String> {
        val label = texts.labels
        val fact = texts.phrases.fact
        return listOfNotNull(
            row.changes[TARGET_AMOUNT]?.let { fact(label.target, money(it.new)) },
            row.changes[TARGET_DATE]?.new?.let { fact(label.targetDate, day(it)) },
            row.changes[SAVED_BEFORE_TRACKING]
                ?.takeUnless { it.new == "0" }
                ?.let { fact(label.saved, money(it.new)) },
        )
    }

    /** A line for each editable field the row changed, in a fixed order. */
    private fun editedLines(row: AuditEntry): List<String> {
        val label = texts.labels
        val change = texts.phrases.change
        return listOfNotNull(
            row.changes[NAME]?.let { change(label.name, it.old ?: unknown, it.new ?: unknown) },
            row.changes[TARGET_AMOUNT]?.let { change(label.target, money(it.old), money(it.new)) },
            row.changes[TARGET_DATE]?.let { dateChange(it.old, it.new) },
            row.changes[SAVED_BEFORE_TRACKING]?.let { change(label.saved, money(it.old), money(it.new)) },
        )
    }

    /** "Target date removed" when it was cleared; else old to new, the old side "none" when there was no date. */
    private fun dateChange(
        old: String?,
        new: String?,
    ): String {
        val label = texts.labels.targetDate
        return if (new == null) {
            texts.phrases.removed(label)
        } else {
            texts.phrases.change(label, old?.let(::day) ?: texts.values.none, day(new))
        }
    }

    private fun money(raw: String?): String = moneyText(raw, unknown)

    private fun day(raw: String): String = storedDayOrNull(raw)?.let(texts.values.day) ?: unknown
}
