package dev.imagh.pft.app.ui.recurring

import dev.imagh.pft.app.ui.common.HistoryNames
import dev.imagh.pft.app.ui.common.MomentWords
import dev.imagh.pft.app.ui.transactions.HistoryFixtures
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.audit.AuditEntry
import dev.imagh.pft.ledger.audit.AuditSource
import dev.imagh.pft.ledger.ids.DeviceId
import dev.imagh.pft.ledger.ids.UserId
import dev.imagh.pft.recurring.RuleMode
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** Hand-built audit rows of a recurring rule and its occurrences, English words and names for the mapper's tests. */
internal object RecurringHistoryFixtures {
    const val RULE = "rr-1"

    /** A row about the rule; [changes] are given as `field to (old, new)`. */
    fun rule(
        id: String,
        at: String,
        action: AuditAction,
        vararg changes: Pair<String, Pair<String?, String?>>,
        user: UserId = HistoryFixtures.akash,
        device: DeviceId = HistoryFixtures.pixel,
    ): AuditEntry =
        HistoryFixtures.entry(id, at, "recurring_rule" to RULE, action, *changes, user = user, device = device)

    /** A row about the occurrence [occurrence], written by [source]. */
    fun occurrence(
        id: String,
        at: String,
        action: AuditAction,
        vararg changes: Pair<String, Pair<String?, String?>>,
        occurrence: String = "o-1",
        source: AuditSource = AuditSource.MANUAL,
        user: UserId = HistoryFixtures.akash,
        device: DeviceId = HistoryFixtures.pixel,
    ): AuditEntry =
        HistoryFixtures.entry(
            id,
            at,
            "recurring_occurrence" to occurrence,
            action,
            *changes,
            user = user,
            device = device,
            source = source,
        )

    /** The row that creates occurrence [occurrence] of [due] in [state] (a CREATED one points at a transaction). */
    fun occurrenceCreated(
        id: String,
        at: String,
        due: String,
        state: String,
        occurrence: String = "o-1",
        source: AuditSource = AuditSource.MANUAL,
        user: UserId = HistoryFixtures.akash,
        device: DeviceId = HistoryFixtures.pixel,
    ): AuditEntry =
        occurrence(
            id,
            at,
            AuditAction.CREATE,
            "rule_id" to (null to RULE),
            "due_date" to (null to due),
            "state" to (null to state),
            *(if (state == "CREATED") arrayOf("transaction_id" to (null to "t-9")) else emptyArray()),
            occurrence = occurrence,
            source = source,
            user = user,
            device = device,
        )

    /** The row that creates the rule "Netflix" at ₹649.00 a month on HDFC, in Groceries, tagged Trip and Gift. */
    fun created(
        id: String = "e1",
        at: String = "2026-10-01T06:00:00Z",
    ) = rule(
        id,
        at,
        AuditAction.CREATE,
        "name" to (null to "Netflix"),
        "amount" to (null to "64900"),
        "account_id" to (null to "a-hdfc"),
        "category_id" to (null to "c-groc"),
        "tag_ids" to (null to "g-gift,g-trip"),
        "mode" to (null to "CONFIRM"),
        "status" to (null to "ACTIVE"),
    )

    /** An edit row; only what changed is in [changes]. */
    fun edited(
        id: String,
        at: String,
        vararg changes: Pair<String, Pair<String?, String?>>,
    ) = rule(id, at, AuditAction.UPDATE, *changes)

    /**
     * A status row: [from] to [to]. As the service writes it, a pause or cancel records the day the status began
     * (`status_since` null to [since]) and a resume the day the rule had stopped (that [since] to null). A [since] of
     * null leaves the column out, as a row that lost it would.
     */
    fun status(
        id: String,
        at: String,
        from: String,
        to: String,
        user: UserId = HistoryFixtures.akash,
        device: DeviceId = HistoryFixtures.pixel,
        since: String? = "2026-11-03",
    ) = rule(
        id,
        at,
        AuditAction.UPDATE,
        "status" to (from to to),
        *listOfNotNull(
            since?.let { "status_since" to (if (to == "ACTIVE") it to null else null to it) },
        ).toTypedArray(),
        user = user,
        device = device,
    )

    val names: HistoryNames = HistoryFixtures.names

    private val timeFormat = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm").withZone(ZoneOffset.UTC)
    private val dayFormat = DateTimeFormatter.ofPattern("d MMM")
    private val dateFormat = DateTimeFormatter.ofPattern("d MMM yyyy")

    val texts =
        RecurringHistoryTexts(
            titles =
                RecurringHistoryTitles(
                    created = "Created",
                    edited = "Edited",
                    deleted = "Deleted",
                    restored = "Restored",
                    status =
                        RecurringHistoryStatusTitles(
                            paused = "Paused",
                            cancelled = "Cancelled",
                            resumed = "Resumed",
                            resumedSkipping = { count ->
                                "Resumed · $count ${if (count == 1) "date" else "dates"} skipped"
                            },
                        ),
                ),
            labels =
                RecurringHistoryLabels(
                    name = "Name",
                    amount = "Amount",
                    account = "Account",
                    toAccount = "To",
                    category = "Category",
                    other = RecurringHistoryOtherLabels("Tags", "Ends on", "Dates", "When due", "Status"),
                ),
            values =
                RecurringHistoryValues(
                    unknown = "unknown",
                    none = "none",
                    day = { dayFormat.format(it) },
                    date = { dateFormat.format(it) },
                    mode = { mode: RuleMode -> mode.name.lowercase() },
                ),
            outcomes =
                RecurringHistoryOutcomes(
                    addedAutomatically = "added automatically",
                    confirmed = "you confirmed",
                    skipped = "skipped",
                    waiting = "waiting for you",
                ),
            phrases =
                RecurringHistoryPhrases(
                    change = { label, from, to -> "$label $from → $to" },
                    fact = { label, value -> "$label $value" },
                    dated = { day, outcome -> "$day: $outcome" },
                ),
            moment =
                MomentWords(
                    date = { timeFormat.format(it) },
                    time = { timeFormat.format(it) },
                    byline = { user, device -> "by $user on $device" },
                ),
        )
}
