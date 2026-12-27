package dev.imagh.pft.app.ui.transactions

import dev.imagh.pft.app.ui.common.HistoryEntry
import dev.imagh.pft.app.ui.common.HistoryNames
import dev.imagh.pft.app.ui.common.HistoryRefs
import dev.imagh.pft.app.ui.common.OLDEST_FIRST
import dev.imagh.pft.app.ui.common.entryOf
import dev.imagh.pft.app.ui.common.moneyText
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.audit.AuditEntry
import dev.imagh.pft.ledger.audit.FieldChange
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.TxnState
import java.time.DateTimeException
import java.time.Instant

/** How a stored value is turned into words. */
private enum class Kind { TEXT, AMOUNT, DATE, ACCOUNT, CATEGORY, TAGS, BUDGETS, TYPE, STATE }

/** A column of an audit row that history shows: its key, the label to give it and how its value reads. */
private class Column(
    val key: String,
    val field: HistoryField,
    val kind: Kind,
)

/** The audit `entityType` of a transaction's own rows. */
private const val TRANSACTION = "ledger_transaction"

/** The audit `entityType` of an item's rows. */
private const val ITEM = "transaction_line"

/** The audit column that holds an item's place in its transaction. */
private const val POSITION = "position"

/** The audit column that holds an account id. */
private const val ACCOUNT_KEY = "account_id"

/** The audit column that holds the loan an expense is an EMI of (slice F). */
private const val LOAN_KEY = "loan_id"

/** The audit column that holds the loan a purchase was converted into (slice F). */
private const val CONVERTED_KEY = "neutralised_by_loan_id"

/** The audit column that holds the goal a transaction counts towards (slice G). */
private const val GOAL_KEY = "goal_id"

/**
 * What of a transaction history shows, **in this order** (never the order an audit row happened to store its fields
 * in). The rest of a row (`direction`, `source`, the message and group facts) is bookkeeping, not for the user.
 */
private val TRANSACTION_COLUMNS =
    listOf(
        Column("type", HistoryField.TYPE, Kind.TYPE),
        Column("amount", HistoryField.AMOUNT, Kind.AMOUNT),
        Column("occurred_at", HistoryField.DATE, Kind.DATE),
        Column(ACCOUNT_KEY, HistoryField.ACCOUNT, Kind.ACCOUNT),
        Column("title", HistoryField.TITLE, Kind.TEXT),
        Column("description", HistoryField.DESCRIPTION, Kind.TEXT),
        Column("bank_ref", HistoryField.BANK_REF, Kind.TEXT),
        Column("budget_ids", HistoryField.BUDGETS, Kind.BUDGETS),
        Column("state", HistoryField.STATUS, Kind.STATE),
    )

/** What of an item's rows shows, in this order; `position` only numbers the item. */
private val ITEM_COLUMNS =
    listOf(
        Column("amount", HistoryField.AMOUNT, Kind.AMOUNT),
        Column("category_id", HistoryField.CATEGORY, Kind.CATEGORY),
        Column("tag_ids", HistoryField.TAGS, Kind.TAGS),
        Column("note", HistoryField.NOTE, Kind.TEXT),
    )

/**
 * Turns the audit rows of one transaction and its items into labelled history (slice C D10): a pure function of
 * the rows, the resolved names and the words, so it needs no database and no resources.
 *
 * - **Entries.** One per audit row, **newest first** (the rows are sorted by time and then by entry id, so the
 *   order never depends on how they were handed in). A transaction row is "Created", "Edited" (with one line per
 *   changed field), "Deleted" or "Restored". An item row is "Item n added" (with what it was added with),
 *   "Item n removed", "Item n restored", or "Edited" with lines "Item n · Category Groceries → Stationery". An
 *   update that changes nothing the user can see (an item only renumbered, a `direction` flip) is **not an entry**.
 * - **Item numbers.** An item is "Item n" with the position it had when the row was written: the mapper follows
 *   each item's `position` through its rows, so a removal's renumbering of its siblings is followed and a
 *   removed item keeps the number it had. An item whose position was never seen reads "An item".
 * - **Names, never ids.** An account, category, tag, budget, user or device with no name in [HistoryNames] reads as
 *   the unknown word, so no raw id, number or date is ever drawn. A tag or budget list reads as names sorted by
 *   name without regard to case.
 * - **Transfers.** With [toHistory]'s `incoming` leg id, the outgoing leg's rows carry the history ("From account")
 *   and the incoming leg adds only its own account change ("To account"): everything else on it repeats the
 *   outgoing leg's row and would show every action twice. Its goal change is shown too, because a transfer's goal
 *   is on the incoming leg only (slice G, GD4).
 * - **Goals.** A changed `goal_id` reads "Added to goal X" (a move included) or "Removed from goal", after the loan
 *   lines.
 *
 * Nothing is logged.
 */
internal object TransactionHistoryMapper {
    /**
     * Every record [entries] point at, so the caller reads their names (and nothing more). Ids are collected from
     * the old and new side of each change, deleted records' included.
     */
    fun referencedIds(entries: List<AuditEntry>): HistoryRefs {
        val accounts = mutableSetOf<String>()
        val categories = mutableSetOf<String>()
        val tags = mutableSetOf<String>()
        val budgets = mutableSetOf<String>()
        val loans = mutableSetOf<String>()
        val goals = mutableSetOf<String>()
        entries.forEach { entry ->
            entry.changes.valuesOf(LOAN_KEY).let(loans::addAll)
            entry.changes.valuesOf(CONVERTED_KEY).let(loans::addAll)
            entry.changes.valuesOf(GOAL_KEY).let(goals::addAll)
            entry.changes.valuesOf(ACCOUNT_KEY).let(accounts::addAll)
            entry.changes.valuesOf("category_id").let(categories::addAll)
            entry.changes
                .valuesOf("tag_ids")
                .flatMap { it.split(TAG_SEPARATOR) }
                .let(tags::addAll)
            entry.changes
                .valuesOf("budget_ids")
                .flatMap { it.split(TAG_SEPARATOR) }
                .let(budgets::addAll)
        }
        return HistoryRefs(
            accounts = accounts,
            categories = categories,
            tags = tags,
            users = entries.map { it.userId }.toSet(),
            devices = entries.map { it.deviceId }.toSet(),
            budgets = budgets,
            loans = loans,
            goals = goals,
        )
    }

    /**
     * The history of [entries], newest first.
     *
     * @param entries the audit rows of the transaction and its items, in any order.
     * @param names the names the rows point at.
     * @param texts the words.
     * @param incoming the id of a transfer's incoming leg, or null for an expense or income.
     */
    fun toHistory(
        entries: List<AuditEntry>,
        names: HistoryNames,
        texts: HistoryTexts,
        incoming: String? = null,
    ): List<HistoryEntry> {
        val render = Rendering(names, texts, incoming)
        return entries
            .sortedWith(OLDEST_FIRST)
            .mapNotNull(render::entry)
            .asReversed()
    }

    private fun Map<String, FieldChange>.valuesOf(key: String): List<String> =
        this[key]?.let { listOfNotNull(it.old, it.new) }.orEmpty()
}

/** The separator the audit trail puts between an item's tag ids, and between a transaction's budget ids. */
private const val TAG_SEPARATOR = ","

/** One run of [TransactionHistoryMapper.toHistory]: it remembers each item's position as the rows go by. */
private class Rendering(
    private val names: HistoryNames,
    private val texts: HistoryTexts,
    private val incoming: String?,
) {
    private val positions = mutableMapOf<String, Int>()
    private val values = ValueRendering(names, texts)

    fun entry(row: AuditEntry): HistoryEntry? {
        val shown =
            when (row.entityType) {
                TRANSACTION -> if (row.entityId == incoming) incomingLeg(row) else transaction(row)
                ITEM -> item(row)
                else -> null
            }
        return shown?.let { (title, changes) ->
            names.entryOf(row, title, changes, texts.moment, texts.values.unknown)
        }
    }

    private fun transaction(row: AuditEntry): Shown? =
        when (row.action) {
            AuditAction.CREATE -> Shown(texts.titles.created, emptyList())
            AuditAction.DELETE -> Shown(texts.titles.deleted, emptyList())
            AuditAction.RESTORE -> Shown(texts.titles.restored, emptyList())
            AuditAction.UPDATE -> {
                // The shown columns that changed, then the loan link, the conversion and the goal; nothing at all is
                // no entry.
                val lines =
                    changed(row, TRANSACTION_COLUMNS) { it.label() }.orEmpty() +
                        values.loanLines(row.changes) +
                        values.goalLines(row.changes)
                if (lines.isEmpty()) null else Shown(texts.titles.edited, lines)
            }
            AuditAction.ARCHIVE, AuditAction.UNARCHIVE -> null
        }

    /** The incoming leg of a transfer: only its own account change, labelled "To account", and its goal change. */
    private fun incomingLeg(row: AuditEntry): Shown? {
        if (row.action != AuditAction.UPDATE) return null
        val account = TRANSACTION_COLUMNS.single { it.key == ACCOUNT_KEY }
        val lines =
            changed(row, listOf(account)) { texts.changes.field(HistoryField.TO_ACCOUNT) }.orEmpty() +
                values.goalLines(row.changes)
        return if (lines.isEmpty()) null else Shown(texts.titles.edited, lines)
    }

    private fun item(row: AuditEntry): Shown? {
        val label = texts.item.label(positionAt(row))
        return when (row.action) {
            AuditAction.CREATE -> Shown(texts.item.added(label), facts(row))
            AuditAction.DELETE -> Shown(texts.item.removed(label), emptyList())
            AuditAction.RESTORE -> Shown(texts.item.restored(label), emptyList())
            AuditAction.UPDATE ->
                changed(row, ITEM_COLUMNS) { column -> column.label() }
                    ?.map { texts.item.change(label, it) }
                    ?.let { Shown(texts.titles.edited, it) }
            AuditAction.ARCHIVE, AuditAction.UNARCHIVE -> null
        }
    }

    /**
     * The place item [row] has: the position the row sets (its new one, or the one a removal had), else the one
     * seen before. Remembers it, so the item's later rows are numbered the same way.
     */
    private fun positionAt(row: AuditEntry): Int? {
        val change = row.changes[POSITION]
        val seen = change?.new?.toIntOrNull() ?: change?.old?.toIntOrNull() ?: positions[row.entityId]
        if (seen != null && row.action != AuditAction.DELETE) positions[row.entityId] = seen
        return seen
    }

    /** One "Label old → new" line per shown column the row changed, or null if it changed none of them. */
    private fun changed(
        row: AuditEntry,
        columns: List<Column>,
        label: (Column) -> String,
    ): List<String>? =
        columns
            .mapNotNull { column ->
                row.changes[column.key]?.let { change ->
                    texts.changes.change(label(column), value(column, change.old), value(column, change.new))
                }
            }.takeIf { it.isNotEmpty() }

    /** What an added item was added with: one "Label value" line per shown column it set. */
    private fun facts(row: AuditEntry): List<String> =
        ITEM_COLUMNS.mapNotNull { column ->
            row.changes[column.key]?.new?.let { texts.changes.fact(column.label(), value(column, it)) }
        }

    private fun Column.label(): String =
        texts.changes.field(
            if (field == HistoryField.ACCOUNT && incoming != null) HistoryField.FROM_ACCOUNT else field,
        )

    private fun value(
        column: Column,
        raw: String?,
    ): String = values.render(column.kind, raw)
}

/** A history entry before its byline and time: the title and the change lines. */
private typealias Shown = Pair<String, List<String>>

/** Turns a stored audit value into words by the [Kind] of its column; nothing unreadable is ever shown raw. */
private class ValueRendering(
    private val names: HistoryNames,
    private val texts: HistoryTexts,
) {
    fun render(
        kind: Kind,
        raw: String?,
    ): String {
        if (raw == null) return texts.values.none
        val unknown = texts.values.unknown
        return when (kind) {
            Kind.TEXT -> raw
            Kind.AMOUNT -> moneyText(raw, unknown)
            Kind.DATE -> instantOrNull(raw)?.let(texts.moment.date) ?: unknown
            Kind.ACCOUNT -> named(names.accounts, raw)
            Kind.CATEGORY -> named(names.categories, raw)
            Kind.TAGS -> namesOf(names.tags, raw)
            Kind.BUDGETS -> namesOf(names.budgets, raw)
            Kind.TYPE -> enumLabel(TransactionType.entries, raw, texts.values.typeLabel)
            Kind.STATE -> enumLabel(TxnState.entries, raw, texts.values.stateLabel)
        }
    }

    /**
     * "Linked to loan X" or "Unlinked from loan" for a changed `loan_id`, then "Converted to EMI · X" or "Conversion
     * undone" for a changed `neutralised_by_loan_id`; a loan with no name reads as unknown. None for a row that
     * changed neither.
     */
    fun loanLines(changes: Map<String, FieldChange>): List<String> =
        listOfNotNull(
            changes[LOAN_KEY]?.let { change ->
                change.new?.let { texts.links.loans.linked(named(names.loans, it)) } ?: texts.links.loans.unlinked
            },
            changes[CONVERTED_KEY]?.let { change ->
                change.new?.let { texts.links.loans.converted(named(names.loans, it)) }
                    ?: texts.links.loans.conversionUndone
            },
        )

    /** "Added to goal X" or "Removed from goal" for a changed `goal_id`; none for a row that did not change it. */
    fun goalLines(changes: Map<String, FieldChange>): List<String> =
        listOfNotNull(
            changes[GOAL_KEY]?.let { change ->
                change.new?.let { texts.links.goals.added(named(names.goals, it)) } ?: texts.links.goals.removed
            },
        )

    private fun named(
        lookup: Map<String, String>,
        id: String,
    ): String = lookup[id] ?: texts.values.unknown

    /** The word for the entry of [entries] named [raw] (matched by name, never by position), or unknown. */
    private fun <E : Enum<E>> enumLabel(
        entries: List<E>,
        raw: String,
        label: (E) -> String,
    ): String = entries.firstOrNull { it.name == raw }?.let(label) ?: texts.values.unknown

    /** The names of the comma-separated ids [raw], sorted by name ignoring case, then exactly; no name: unknown. */
    private fun namesOf(
        lookup: Map<String, String>,
        raw: String,
    ): String =
        raw
            .split(TAG_SEPARATOR)
            .map { named(lookup, it) }
            .sortedWith(String.CASE_INSENSITIVE_ORDER.thenBy { it })
            .joinToString(", ")

    private fun instantOrNull(raw: String): Instant? =
        try {
            Instant.parse(raw)
        } catch (_: DateTimeException) {
            // Stored text is untrusted like any input: a date that does not read is shown as unknown, never raw.
            null
        }
}
