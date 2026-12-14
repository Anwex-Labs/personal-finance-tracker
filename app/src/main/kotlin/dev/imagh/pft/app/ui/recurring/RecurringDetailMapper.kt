package dev.imagh.pft.app.ui.recurring

import dev.imagh.pft.app.ui.common.MoneyTone
import dev.imagh.pft.app.ui.common.RowAmount
import dev.imagh.pft.app.ui.common.RowBadge
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.recurring.Occurrence
import dev.imagh.pft.recurring.OccurrenceState
import dev.imagh.pft.recurring.RecurringRule
import dev.imagh.pft.recurring.RuleKind
import dev.imagh.pft.recurring.RuleStatus
import dev.imagh.pft.recurring.TemplateProblem
import java.time.LocalDate

/** One label and its value in the detail's facts island. */
internal data class RecurringDetailFact(
    val label: String,
    val value: String,
)

/** What tapping a row of the Dates section does. */
internal sealed interface DateTarget {
    /** The row is not tappable (a skipped date, or one whose transaction was deleted). */
    data object None : DateTarget

    /** Opens the transaction the date added. */
    data class OpenTransaction(
        val id: TransactionId,
    ) : DateTarget

    /** Opens the confirm sheet for the waiting date [dueDate]. */
    data class OpenSheet(
        val dueDate: LocalDate,
    ) : DateTarget
}

/**
 * One past or waiting date of the rule, said once ("1 Dec · Added").
 *
 * @property key identifies the row in the list (the rule's due date is unique).
 * @property text the date and what became of it, as the row is spoken and drawn.
 * @property target what a tap does.
 */
internal data class DateRow(
    val key: String,
    val text: String,
    val target: DateTarget,
)

/**
 * The rule's next upcoming date, which can be confirmed early or skipped (plan §12 Q8).
 *
 * @property dueDate the date; the sheet opens for it.
 * @property text "Next due 1 Jan".
 */
internal data class NextDate(
    val dueDate: LocalDate,
    val text: String,
)

/**
 * Everything the detail screen draws, in words.
 *
 * @property title the rule's name (for a subscription, the provider).
 * @property subtitle "Every month · next 1 Jan", "Paused since 3 Nov" or "Stopped since 3 Nov".
 * @property amount the hero: the rule's amount as a magnitude with the meaning of its type.
 * @property chips the status in words (and "Subscription"): never colour alone.
 * @property attention "Needs attention: account archived", or null when every reference is usable.
 * @property facts the facts island, in order.
 * @property next the next upcoming date, or null for a paused or cancelled rule or one with no date left.
 * @property dates the newest occurrences, newest first.
 */
internal data class RecurringDetailModel(
    val title: String,
    val subtitle: String,
    val amount: RowAmount,
    val chips: List<RowBadge>,
    val attention: String?,
    val facts: List<RecurringDetailFact>,
    val next: NextDate?,
    val dates: List<DateRow>,
)

/**
 * The words and facts of the rule detail (plan ED18). Pure: it only chooses words from what core read (the figures
 * are the rule's own; the only arithmetic is none).
 *
 * **Each thing is said once** (TalkBack speaks the header, each chip and each row as one unit): the status chip names
 * the status and the subtitle adds only the date; a date row is one string, "1 Dec · Added".
 */
internal object RecurringDetailMapper {
    private const val SEPARATOR = " · "
    private const val LIST_SEPARATOR = "; "
    private const val DATE_KEY = "date:"

    /** The detail screen's model for [read] on [today]. */
    fun model(
        read: RecurringDetailRead,
        today: LocalDate,
        texts: RecurringTexts,
        words: RecurringDetailWords,
    ): RecurringDetailModel {
        val rule = read.detail.rule
        return RecurringDetailModel(
            title = rule.name,
            subtitle = subtitle(rule, read.detail.nextDue, today, texts, words),
            amount = RecurringRowMapper.amount(rule),
            chips = chips(rule, texts, words),
            attention = attention(read.detail.problems, words.attention),
            facts = facts(rule, read.names, today, texts, words),
            next =
                read.detail.nextDue?.let {
                    NextDate(it, words.dates.nextDue(texts.schedule.date(it, today)))
                },
            dates = read.detail.recent.map { dateRow(it, read.liveTransactions, today, texts, words.dates) },
        )
    }

    /**
     * "Every month · next 1 Jan" for an active rule ("... · no more dates" past its end), "Paused since 3 Nov", or
     * "Stopped since 3 Nov" for a cancelled one (a rule cancelled while paused keeps the day it was paused).
     */
    private fun subtitle(
        rule: RecurringRule,
        nextDue: LocalDate?,
        today: LocalDate,
        texts: RecurringTexts,
        words: RecurringDetailWords,
    ): String {
        val since = rule.statusSince?.let { texts.schedule.date(it, today) }
        return when {
            rule.status == RuleStatus.ACTIVE -> {
                val next = nextDue?.let { texts.schedule.next(texts.schedule.date(it, today)) }
                listOf(RecurringRowMapper.frequency(rule, texts), next ?: texts.schedule.noMoreDates)
                    .joinToString(SEPARATOR)
            }
            // An inactive rule always says since when (core's RecurringRule checks it).
            rule.status == RuleStatus.PAUSED -> texts.status.pausedSince(checkNotNull(since))
            else -> words.status.stoppedSince(checkNotNull(since))
        }
    }

    private fun chips(
        rule: RecurringRule,
        texts: RecurringTexts,
        words: RecurringDetailWords,
    ): List<RowBadge> {
        val status =
            when (rule.status) {
                RuleStatus.ACTIVE -> words.status.active
                RuleStatus.PAUSED -> words.status.paused
                RuleStatus.CANCELLED -> words.status.cancelled
            }
        return listOfNotNull(
            texts.status.subscription.takeIf { rule.kind == RuleKind.SUBSCRIPTION },
            status,
        ).map { RowBadge(it, MoneyTone.Neutral) }
    }

    /** "Needs attention: account archived; tag deleted": each (record, state) once, in a fixed order. */
    private fun attention(
        problems: Set<TemplateProblem>,
        words: AttentionWords,
    ): String? {
        val reasons =
            problems
                .map { it.record to it.state }
                .distinct()
                .sortedWith(compareBy({ RECORD_ORDER.indexOf(it.first) }, { STATE_ORDER.indexOf(it.second) }))
        return reasons
            .takeIf { it.isNotEmpty() }
            ?.joinToString(LIST_SEPARATOR) { (record, state) -> words.item(words.record(record), words.state(state)) }
            ?.let(words.needsAttention)
    }

    private fun facts(
        rule: RecurringRule,
        names: RuleNames,
        today: LocalDate,
        texts: RecurringTexts,
        words: RecurringDetailWords,
    ): List<RecurringDetailFact> {
        val labels = words.labels
        val values = words.values
        val unknown = values.unknown
        val isTransfer = rule.type == TransactionType.TRANSFER
        val tags =
            rule.tagIds
                .takeIf { it.isNotEmpty() }
                ?.let { names.tags.joinToString(", ").ifEmpty { unknown } }
        return listOfNotNull(
            RecurringDetailFact(labels.schedule.repeats, RecurringRowMapper.frequency(rule, texts)),
            RecurringDetailFact(labels.schedule.firstDue, texts.schedule.date(rule.startDate, today)),
            RecurringDetailFact(labels.schedule.ends, ends(rule, today, texts, values)),
            RecurringDetailFact(labels.schedule.whenDue, values.mode(rule.mode)),
            RecurringDetailFact(
                if (isTransfer) labels.accounts.from else labels.accounts.account,
                names.account ?: unknown,
            ),
            rule.toAccountId?.let {
                RecurringDetailFact(labels.accounts.to, names.toAccount ?: unknown)
            },
            category(rule, names, values)?.let { RecurringDetailFact(labels.category, it) },
            tags?.let { RecurringDetailFact(labels.tags, it) },
        )
    }

    private fun ends(
        rule: RecurringRule,
        today: LocalDate,
        texts: RecurringTexts,
        values: FactValues,
    ): String {
        val endDate = rule.endDate
        val count = rule.maxCount
        return when {
            endDate != null -> values.endsOn(texts.schedule.date(endDate, today))
            count != null -> values.endsAfter(count)
            else -> values.never
        }
    }

    /** The category's name; "Uncategorised" for none; "Unknown" for one with no record; null for a transfer. */
    private fun category(
        rule: RecurringRule,
        names: RuleNames,
        values: FactValues,
    ): String? =
        when {
            rule.type == TransactionType.TRANSFER -> null
            rule.categoryId == null -> values.uncategorised
            else -> names.category ?: values.unknown
        }

    private fun dateRow(
        occurrence: Occurrence,
        live: Set<TransactionId>,
        today: LocalDate,
        texts: RecurringTexts,
        words: DateWords,
    ): DateRow {
        val transaction = occurrence.transactionId
        val (status, target) =
            when (occurrence.state) {
                OccurrenceState.CREATED ->
                    if (transaction != null && transaction in live) {
                        words.added to DateTarget.OpenTransaction(transaction)
                    } else {
                        words.addedThenDeleted to DateTarget.None
                    }
                OccurrenceState.SKIPPED -> words.skipped to DateTarget.None
                OccurrenceState.PENDING -> words.waiting to DateTarget.OpenSheet(occurrence.dueDate)
            }
        return DateRow(
            DATE_KEY + occurrence.dueDate,
            words.row(texts.schedule.date(occurrence.dueDate, today), status),
            target,
        )
    }
}
