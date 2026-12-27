package dev.imagh.pft.app.ui.common

import dev.imagh.pft.ledger.audit.AuditEntry
import dev.imagh.pft.ledger.identity.IdentityService
import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.DeviceId
import dev.imagh.pft.ledger.ids.GoalId
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.ids.TagId
import dev.imagh.pft.ledger.ids.UserId
import dev.imagh.pft.ledger.query.RecordNames
import dev.imagh.pft.money.Paise
import dev.imagh.pft.money.PaiseFormat
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate

/**
 * The names a history needs, looked up by the id text the audit rows hold. Built by the ViewModel from a history
 * mapper's `referencedIds`: names are read **whatever the record's state** (archived and deleted ones
 * included, see `RecordNames`), so a record deleted since an entry was written still reads as its name.
 *
 * @property accounts account names by id.
 * @property categories category names by id.
 * @property tags tag names by id.
 * @property users household members' names.
 * @property devices device labels.
 * @property budgets budget names by id (a transaction's history, D4g), archived and deleted ones included; empty
 *   for a history that names none.
 * @property loans loan names by id (a transaction's history, F7a), closed and deleted ones included; empty for a
 *   history that names none.
 * @property goals goal names by id (a transaction's history, G6b), archived and deleted ones included; empty for a
 *   history that names none.
 */
internal class HistoryNames(
    val accounts: Map<String, String>,
    val categories: Map<String, String>,
    val tags: Map<String, String>,
    val users: Map<UserId, String>,
    val devices: Map<DeviceId, String>,
    val budgets: Map<String, String> = emptyMap(),
    val loans: Map<String, String> = emptyMap(),
    val goals: Map<String, String> = emptyMap(),
)

/**
 * Every record a list of audit rows points at, so the ViewModel knows which names to read.
 *
 * @property accounts account ids (as text).
 * @property categories category ids.
 * @property tags tag ids.
 * @property users the users who wrote the rows.
 * @property devices the devices they wrote them on.
 * @property budgets budget ids (a transaction's history, D4g); empty for a history that points at none.
 * @property loans loan ids (a transaction's history, F7a); empty for a history that points at none.
 * @property goals goal ids (a transaction's history, G6b); empty for a history that points at none.
 */
internal data class HistoryRefs(
    val accounts: Set<String>,
    val categories: Set<String>,
    val tags: Set<String>,
    val users: Set<UserId>,
    val devices: Set<DeviceId>,
    val budgets: Set<String> = emptySet(),
    val loans: Set<String> = emptySet(),
    val goals: Set<String> = emptySet(),
)

/**
 * The names of everything these refs point at, read through [identity] (users and devices) and [names] (accounts,
 * categories, tags, loans and goals, archived and deleted ones included). A record with no name is left out, so a
 * missing name reads as the unknown word. Reads only; nothing is logged.
 *
 * @param budgetName the name of a budget id, for a history that points at budgets; none by default.
 */
internal suspend fun HistoryRefs.resolve(
    identity: IdentityService,
    names: RecordNames,
    budgetName: suspend (String) -> String? = { null },
): HistoryNames =
    HistoryNames(
        accounts = accounts.named { names.account(AccountId(it)) },
        categories = categories.named { names.category(CategoryId(it)) },
        tags = tags.named { names.tag(TagId(it)) },
        users = identity.users().associate { it.id to it.displayName },
        devices = devices.mapNotNull { id -> identity.device(id)?.let { id to it.label } }.toMap(),
        budgets = budgets.named(budgetName),
        loans = loans.named { names.loan(LoanId(it)) },
        goals = goals.named { names.goal(GoalId(it)) },
    )

/**
 * How a moment and a person read.
 *
 * @property date a day (a transaction's own date).
 * @property time the moment an entry was written.
 * @property byline who and where, given a user's name and a device's label.
 */
internal class MomentWords(
    val date: (Instant) -> String,
    val time: (Instant) -> String,
    val byline: (String, String) -> String,
)

/** Entries oldest first, ties broken by the entry's own id (a UUIDv7, so creation order): a total order. */
internal val OLDEST_FIRST: Comparator<AuditEntry> = compareBy({ it.at }, { it.id.value })

/**
 * The history entry of audit row [row]: [title] and [changes] as given, who and where from these names (a user or
 * device with no name reads as [unknown], so no raw id is ever drawn) and when from [moment].
 */
internal fun HistoryNames.entryOf(
    row: AuditEntry,
    title: String,
    changes: List<String>,
    moment: MomentWords,
    unknown: String,
): HistoryEntry =
    HistoryEntry(
        title = title,
        changes = changes,
        byline = moment.byline(users[row.userId] ?: unknown, devices[row.deviceId] ?: unknown),
        time = moment.time(row.at),
    )

/** The name of each id in this set that has one; a blank id (never stored) is skipped, not looked up. */
internal suspend fun Set<String>.named(lookup: suspend (String) -> String?): Map<String, String> =
    filter { it.isNotBlank() }.mapNotNull { id -> lookup(id)?.let { id to it } }.toMap()

/** The separator the audit trail puts between the ids of a record's categories, tags or other id lists. */
internal const val ID_SEPARATOR = ","

/** The ids in a stored, comma-joined list; blank pieces are dropped. */
internal fun ids(raw: String?): List<String> = raw?.split(ID_SEPARATOR).orEmpty().filter { it.isNotBlank() }

/** A stored amount of paise as money ("₹649.00"), or [unknown] when it is missing or not a whole number. */
internal fun moneyText(
    raw: String?,
    unknown: String,
): String = raw?.toLongOrNull()?.let { PaiseFormat.format(Paise(it)) } ?: unknown

/**
 * The day a stored `yyyy-MM-dd` text holds, or null when it is missing or does not read: stored text is untrusted like
 * any input, so a day that does not read is left out, never shown raw.
 */
internal fun storedDayOrNull(raw: String?): LocalDate? =
    try {
        raw?.let(LocalDate::parse)
    } catch (_: DateTimeException) {
        null
    }

/**
 * These names ignoring case, then exactly, a record with no name (null) last and read as [unknown]. A total order,
 * so a list of tags or categories reads the same whatever order its ids were stored in.
 */
internal fun List<String?>.inNameOrder(unknown: String): List<String> =
    sortedWith(
        compareBy<String?> { it == null }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.orEmpty() }
            .thenBy { it.orEmpty() },
    ).map { it ?: unknown }
