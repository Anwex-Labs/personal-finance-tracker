package dev.imagh.pft.app.ui.transactions

import dev.imagh.pft.app.ui.common.HistoryNames
import dev.imagh.pft.app.ui.common.MomentWords
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.audit.AuditEntry
import dev.imagh.pft.ledger.audit.AuditSource
import dev.imagh.pft.ledger.audit.FieldChange
import dev.imagh.pft.ledger.ids.AuditEntryId
import dev.imagh.pft.ledger.ids.DeviceId
import dev.imagh.pft.ledger.ids.UserId
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.TxnState
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** Hand-built audit rows and English texts for the history mapper's tests. Fake data only. */
internal object HistoryFixtures {
    val akash = UserId("u-akash")
    val pixel = DeviceId("d-pixel")
    const val TXN = "t-1"
    const val IN_LEG = "t-2"

    /** An audit row about [subject] (an entity type and id); [changes] are given as `field to (old, new)`. */
    fun entry(
        id: String,
        at: String,
        subject: Pair<String, String>,
        action: AuditAction,
        vararg changes: Pair<String, Pair<String?, String?>>,
        user: UserId = akash,
        device: DeviceId = pixel,
        source: AuditSource = AuditSource.MANUAL,
    ) = AuditEntry(
        id = AuditEntryId(id),
        entityType = subject.first,
        entityId = subject.second,
        action = action,
        changes = changes.associate { (field, pair) -> field to FieldChange(pair.first, pair.second) },
        userId = user,
        deviceId = device,
        source = source,
        at = Instant.parse(at),
    )

    fun txn(
        id: String,
        at: String,
        action: AuditAction,
        vararg changes: Pair<String, Pair<String?, String?>>,
        entityId: String = TXN,
    ) = entry(id, at, "ledger_transaction" to entityId, action, *changes)

    fun line(
        id: String,
        at: String,
        lineId: String,
        action: AuditAction,
        vararg changes: Pair<String, Pair<String?, String?>>,
    ) = entry(id, at, "transaction_line" to lineId, action, *changes)

    val names =
        HistoryNames(
            accounts = mapOf("a-hdfc" to "HDFC", "a-sbi" to "SBI"),
            categories = mapOf("c-groc" to "Groceries", "c-stat" to "Stationery"),
            tags = mapOf("g-trip" to "Trip", "g-gift" to "Gift", "g-cash" to "cash"),
            // Ids sorted (b-goa, b-old, b-wed) read as names out of order (Goa trip, archived trip, Wedding).
            budgets = mapOf("b-goa" to "Goa trip", "b-old" to "archived trip", "b-wed" to "Wedding"),
            loans = mapOf("l-home" to "Home loan", "l-phone" to "iPhone EMI"),
            goals = mapOf("o-fund" to "Emergency fund", "o-car" to "Car"),
            users = mapOf(akash to "Akash"),
            devices = mapOf(pixel to "Pixel"),
        )

    private val dateFormat = DateTimeFormatter.ofPattern("d MMM yyyy").withZone(ZoneOffset.UTC)
    private val timeFormat = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm").withZone(ZoneOffset.UTC)

    val texts =
        HistoryTexts(
            titles = HistoryTitles("Created", "Edited", "Deleted", "Restored"),
            item =
                ItemWords(
                    added = { "$it added" },
                    removed = { "$it removed" },
                    restored = { "$it restored" },
                    label = { if (it == null) "An item" else "Item $it" },
                    change = { item, change -> "$item · $change" },
                ),
            changes =
                ChangeWords(
                    field = { field ->
                        field.name
                            .lowercase()
                            .replace('_', ' ')
                            .replaceFirstChar { it.uppercase() }
                    },
                    change = { label, from, to -> "$label $from → $to" },
                    fact = { label, value -> "$label $value" },
                ),
            values =
                ValueWords(
                    none = "none",
                    unknown = "unknown",
                    typeLabel = { type: TransactionType -> type.name.lowercase().replaceFirstChar { it.uppercase() } },
                    stateLabel = { state: TxnState -> state.name.lowercase().replaceFirstChar { it.uppercase() } },
                ),
            moment =
                MomentWords(
                    date = { dateFormat.format(it) },
                    time = { timeFormat.format(it) },
                    byline = { user, device -> "by $user on $device" },
                ),
            links =
                LinkWords(
                    loans =
                        LoanLinkWords(
                            linked = { "Linked to loan $it" },
                            unlinked = "Unlinked from loan",
                            converted = { "Converted to EMI · $it" },
                            conversionUndone = "Conversion undone",
                        ),
                    goals = GoalLinkWords(added = { "Added to goal $it" }, removed = "Removed from goal"),
                ),
        )
}
