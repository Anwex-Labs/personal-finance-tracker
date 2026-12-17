package dev.imagh.pft.recurring

import dev.imagh.pft.ledger.audit.AuditSource
import dev.imagh.pft.ledger.audit.AuditedWriter
import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.ledger.loan.LoanLinks
import dev.imagh.pft.ledger.query.TimeWindow
import dev.imagh.pft.ledger.transaction.LineDraft
import dev.imagh.pft.ledger.transaction.TransactionDraft
import dev.imagh.pft.ledger.transaction.TransactionService
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.TransferDraft
import dev.imagh.pft.ledger.transaction.TransferService
import dev.imagh.pft.ledger.tx.TransactionRunner
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.ledger.validation.Validation
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.schedule.OccurrenceEngine
import dev.imagh.pft.recurring.schedule.SCHEDULE_YEARS
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.CancellationException

/** The kind of record, for errors (never a name). */
private const val RULE = "recurring_rule"

/**
 * Turns the dates rules have fallen due on into what the user sees: unverified transactions for AUTO rules,
 * waiting ("pending") occurrences for ask-first rules (plan ED8). It writes no transaction itself: only the
 * ledger services do, through their recurring entry points, so the sum invariant cannot be skipped.
 *
 * **Never silent, never twice, never in the future** (CLAUDE.md §3.8):
 * - the dates to write are every due date from the rule's start through its last day (today, or the day it was
 *   paused or cancelled) **minus the dates that already have a row**, so it is correct whatever order dates were
 *   handled in and a second run writes nothing;
 * - each date is its **own transaction** that first looks for its row, so a crash leaves a prefix done and the
 *   next run fills the rest, and a row another run wrote since is left alone;
 * - an AUTO date the ledger refuses because a record the rule uses is gone, archived or of the wrong kind
 *   (plan ED11) rolls back and is written as a PENDING occurrence instead, counted as blocked;
 * - any other failure for a rule is counted, never hidden, and stops only that rule: the dates before it stay,
 *   nothing is written for the failed date, and the next run retries it. **A cancellation is never caught.**
 *
 * Nothing is logged here and the [CatchUpResult] holds counts only.
 *
 * @param runner the transaction each date, confirm and skip runs in.
 * @param writer the audited write path for occurrences.
 * @param stores the rule and occurrence stores.
 * @param transactions creates an expense or income through `createRecurring`.
 * @param transfers creates a transfer through `createRecurring`.
 * @param links links the transaction of an EMI rule to its loan (plan FD12).
 */
class RecurringCatchUp(
    private val runner: TransactionRunner,
    private val writer: AuditedWriter,
    private val stores: RecurringStores,
    private val transactions: TransactionService,
    private val transfers: TransferService,
    private val links: LoanLinks,
) {
    /**
     * Writes every due date of every live rule up to [today] that has no row yet.
     *
     * @param today the current date in [zone]; nothing after it is ever written.
     * @param zone the zone a due date's start of day is measured in (the transaction's time).
     * @return how many dates became transactions, waiting dates and blocked dates, and how many rules failed.
     * @throws CancellationException if the caller was cancelled: the date in flight is rolled back.
     */
    suspend fun catchUp(
        today: LocalDate,
        zone: ZoneId,
    ): CatchUpResult {
        val tally = Tally()
        for (rule in stores.rules.allLive().sortedBy { it.meta.id.value }) {
            val failure = runCatching { catchUpRule(rule, today, zone, tally) }.exceptionOrNull()
            if (failure is CancellationException || failure is Error) throw failure
            if (failure != null) tally.failedRules++
        }
        return tally.result()
    }

    /**
     * The user accepts the transaction of [ruleId] for [dueDate]: it is written as a **verified** one (audited
     * as the user, with the same deterministic id catch-up would have used) and the date's occurrence becomes
     * CREATED, whether it was waiting or had no row yet. Nothing here is created twice: a date already
     * created is returned as it is (the adjustment of a repeat is ignored, though a malformed one — a bad
     * amount or a year out of range — is still refused), and one already skipped is refused.
     *
     * Only an **actionable** date may be confirmed when it has no row: a due date that is today or earlier, or
     * the rule's next one (the first due date after today with no row, active rules only), so paying rent early
     * does not ask again on the day; for a paused or cancelled rule, only dates up to the day it stopped. A
     * date that already has a row is always reachable (a waiting date stays so even if the rule's end date was
     * moved before it).
     *
     * @param adjust the amount and day the user changed, if any (null keeps the rule's amount and the due date).
     * @param today the current date in [zone].
     * @return the occurrence, now CREATED.
     * @throws LedgerError.NotFound / [LedgerError.Deleted] for an unknown or deleted rule.
     * @throws LedgerError.InvalidRange for a date that is not actionable, or a day outside years 1 to 9999.
     * @throws LedgerError.AmountNotPositive / [LedgerError.AmountTooLarge] for the adjusted amount.
     * @throws LedgerError.AlreadyHandled if the date was skipped.
     * @throws LedgerError.NotFound / [LedgerError.Deleted] / [LedgerError.Archived] /
     *   [LedgerError.KindMismatch] from the ledger when the rule's account, category or tag can no longer be
     *   used; nothing is written, the date stays as it was, and the rule has to be edited first. An **EMI rule
     *   cannot be edited** ([LedgerError.ManagedByLoan]): if its loan was deleted directly (not through
     *   `LoanScheduleService`, which deletes the rule too) the refusal is `Deleted("loan")`, nothing is written,
     *   and the date can only be skipped, or the loan restored.
     */
    suspend fun confirm(
        ruleId: RecurringRuleId,
        dueDate: LocalDate,
        adjust: ConfirmAdjust,
        today: LocalDate,
        zone: ZoneId,
    ): Occurrence =
        runner.inTransaction {
            val rule = Validation.requireNotDeleted(stores.rules.get(ruleId), RULE)
            val valid = adjust.checked()
            val existing = stores.occurrences.get(RecurringIds.occurrence(ruleId, dueDate))
            alreadyDone(existing, OccurrenceState.CREATED) ?: run {
                if (existing == null) requireActionable(rule, dueDate, today)
                val transaction = createTransaction(rule, dueDate, valid, zone, confirmed = true)
                settle(rule, dueDate, existing, Settlement(OccurrenceState.CREATED, transaction, AuditSource.MANUAL))
            }
        }

    /**
     * The user declines [ruleId]'s [dueDate]: its occurrence becomes SKIPPED (audited as the user), whether it
     * was waiting or had no row yet, and no transaction is created. Skipping a skipped date is a no-op;
     * a created one is refused. The same dates are actionable as for [confirm].
     *
     * @param today the current date.
     * @return the occurrence, now SKIPPED.
     * @throws LedgerError.NotFound / [LedgerError.Deleted] for an unknown or deleted rule.
     * @throws LedgerError.InvalidRange for a date that is not actionable.
     * @throws LedgerError.AlreadyHandled if a transaction was created for the date.
     */
    suspend fun skip(
        ruleId: RecurringRuleId,
        dueDate: LocalDate,
        today: LocalDate,
    ): Occurrence =
        runner.inTransaction {
            val rule = Validation.requireNotDeleted(stores.rules.get(ruleId), RULE)
            val existing = stores.occurrences.get(RecurringIds.occurrence(ruleId, dueDate))
            alreadyDone(existing, OccurrenceState.SKIPPED) ?: run {
                if (existing == null) requireActionable(rule, dueDate, today)
                settle(rule, dueDate, existing, Settlement(OccurrenceState.SKIPPED, null, AuditSource.MANUAL))
            }
        }

    /** Writes the missing dates of [rule], oldest first, one transaction each; stops at the first failure. */
    private suspend fun catchUpRule(
        rule: RecurringRule,
        today: LocalDate,
        zone: ZoneId,
        tally: Tally,
    ) {
        val handled =
            stores.occurrences
                .forRule(rule.meta.id)
                .map { it.dueDate }
                .toSet()
        val missing = OccurrenceEngine.dueDates(rule.schedule, rule.startDate, lastDayFor(rule, today)) - handled
        for (date in missing) tally.count(writeDate(rule, date, zone))
    }

    /** One due date in its own transaction; an AUTO date the ledger refuses for a reference waits instead. */
    private suspend fun writeDate(
        rule: RecurringRule,
        date: LocalDate,
        zone: ZoneId,
    ): DateOutcome =
        try {
            runner.inTransaction {
                when {
                    stores.occurrences.get(RecurringIds.occurrence(rule.meta.id, date)) != null ->
                        DateOutcome.HANDLED
                    rule.mode == RuleMode.AUTO -> {
                        val transaction = createTransaction(rule, date, ConfirmAdjust(), zone, confirmed = false)
                        settle(
                            rule,
                            date,
                            null,
                            Settlement(OccurrenceState.CREATED, transaction, AuditSource.RECURRING),
                        )
                        DateOutcome.CREATED
                    }
                    else -> {
                        settle(rule, date, null, WAITING)
                        DateOutcome.PENDING
                    }
                }
            }
        } catch (e: LedgerError) {
            if (rule.mode != RuleMode.AUTO || !e.isUnusableReference()) throw e
            // The first block rolled back whole; a row another run wrote meanwhile fails this insert (the id is
            // derived and the pair is unique), which is counted as a failed rule and retried, never a duplicate.
            runner.inTransaction {
                settle(rule, date, null, WAITING)
                DateOutcome.BLOCKED
            }
        }

    /**
     * Writes the transaction of [rule] for [due] through the ledger (the ED6 ids), with [adjust]'s amount and
     * day if it has them, dated at the start of the day in [zone], and returns the id the occurrence points at:
     * the transaction's, or a transfer's outgoing leg's.
     */
    private suspend fun createTransaction(
        rule: RecurringRule,
        due: LocalDate,
        adjust: ConfirmAdjust,
        zone: ZoneId,
        confirmed: Boolean,
    ): TransactionId {
        val amount = adjust.amount ?: rule.amount
        val occurredOn = adjust.occurredOn ?: due
        val at = Instant.ofEpochMilli(TimeWindow.ofDates(occurredOn, occurredOn, zone).startMs)
        return if (rule.type == TransactionType.TRANSFER) {
            val group = RecurringIds.transferGroup(rule.meta.id, due)
            transfers
                .createRecurring(group, rule.transferDraft(amount, at), confirmed)
                .out.transaction.meta.id
        } else {
            val id = RecurringIds.transaction(rule.meta.id, due)
            val created =
                transactions
                    .createRecurring(id, rule.transactionDraft(amount, at), confirmed)
                    .transaction.meta.id
            linkEmi(rule, created, confirmed)
            created
        }
    }

    /**
     * Links [transaction], just written for an EMI rule, to the rule's loan, in the date's own transaction and
     * attributed like the transaction itself (the user for a confirm, the engine otherwise). A loan the ledger
     * refuses (gone or deleted) throws, which rolls the whole date back: never a half-linked EMI (plan FD12).
     */
    private suspend fun linkEmi(
        rule: RecurringRule,
        transaction: TransactionId,
        confirmed: Boolean,
    ) {
        val loanId = rule.loanId ?: return
        links.linkEmi(transaction, loanId, if (confirmed) AuditSource.MANUAL else AuditSource.RECURRING)
    }

    /**
     * Refuses a date the user may not act on yet (plan ED9): not a due date of [rule], or beyond its last day
     * (today, or the day it stopped) and not the next date that has no row, which only an active rule offers.
     */
    private suspend fun requireActionable(
        rule: RecurringRule,
        dueDate: LocalDate,
        today: LocalDate,
    ) {
        var reachable = dueDate <= lastDayFor(rule, today)
        if (!reachable && rule.status == RuleStatus.ACTIVE) {
            val handled =
                stores.occurrences
                    .forRule(rule.meta.id)
                    .map { it.dueDate }
                    .toSet()
            reachable = dueDate == RuleDates.next(rule, handled, today.plusDays(1))
        }
        if (!reachable || !OccurrenceEngine.isDueDate(rule.schedule, dueDate)) throw LedgerError.InvalidRange()
    }

    /** Inserts the occurrence of [rule] on [date], or moves the [existing] one as [to] says, audited as it says. */
    private suspend fun settle(
        rule: RecurringRule,
        date: LocalDate,
        existing: Occurrence?,
        to: Settlement,
    ): Occurrence =
        if (existing == null) {
            writer.create(stores.occurrences, RecurringIds.occurrence(rule.meta.id, date), to.source) {
                Occurrence(it, rule.meta.id, date, to.state, to.transactionId)
            }
        } else {
            writer.update(stores.occurrences, existing.meta.id, to.source) {
                it.copy(state = to.state, transactionId = to.transactionId)
            }
        }
}

/** The state a date's occurrence moves to, the transaction it points at, and who is audited as doing it. */
private class Settlement(
    val state: OccurrenceState,
    val transactionId: TransactionId?,
    val source: AuditSource,
)

/** The engine puts a date it could not or must not create by itself in front of the user. */
private val WAITING = Settlement(OccurrenceState.PENDING, null, AuditSource.RECURRING)

/** What happened to one due date. */
private enum class DateOutcome { CREATED, PENDING, BLOCKED, HANDLED }

/** The running counts of one catch-up. */
private class Tally {
    private var created = 0
    private var pending = 0
    private var blocked = 0
    var failedRules = 0

    fun count(outcome: DateOutcome) {
        when (outcome) {
            DateOutcome.CREATED -> created++
            DateOutcome.PENDING -> pending++
            DateOutcome.BLOCKED -> blocked++
            DateOutcome.HANDLED -> Unit
        }
    }

    fun result() = CatchUpResult(created, pending, blocked, failedRules)
}

/**
 * The last day a rule has due dates to handle: [today] while active, otherwise the day it was paused or
 * cancelled (never later than today).
 */
private fun lastDayFor(
    rule: RecurringRule,
    today: LocalDate,
): LocalDate = rule.statusSince?.let { minOf(today, it) } ?: today

/** Whether this refusal means a record the rule uses can no longer be used (plan ED11), so the date waits. */
private fun LedgerError.isUnusableReference() =
    this is LedgerError.NotFound ||
        this is LedgerError.Deleted ||
        this is LedgerError.Archived ||
        this is LedgerError.KindMismatch

/**
 * Plan ED5's final states for an action that would leave a date as [target]: [existing] itself when it already
 * is (a no-op), null when the action may go on (no row, or waiting).
 *
 * @throws LedgerError.AlreadyHandled when the date was finally settled the other way.
 */
private fun alreadyDone(
    existing: Occurrence?,
    target: OccurrenceState,
): Occurrence? =
    when (existing?.state) {
        null, OccurrenceState.PENDING -> null
        target -> existing
        else -> throw LedgerError.AlreadyHandled()
    }

/** This adjustment with the amount and the day checked (a null stays null). */
private fun ConfirmAdjust.checked(): ConfirmAdjust {
    amount?.let { Validation.requireAmount(it) }
    if (occurredOn != null && occurredOn.year !in SCHEDULE_YEARS) throw LedgerError.InvalidRange()
    return this
}

/** The expense or income of one date: one item from the rule's category and tags, titled with its name. */
private fun RecurringRule.transactionDraft(
    amount: Paise,
    at: Instant,
) = TransactionDraft(
    type = type,
    amount = amount,
    occurredAt = at,
    accountId = accountId,
    title = name,
    lines = listOf(LineDraft(amount = amount, categoryId = categoryId, tagIds = tagIds)),
)

/** The transfer of one date, titled with the rule's name. */
private fun RecurringRule.transferDraft(
    amount: Paise,
    at: Instant,
) = TransferDraft(
    from = accountId,
    to = checkNotNull(toAccountId) { "A recurring transfer has a destination" },
    amount = amount,
    occurredAt = at,
    title = name,
    tagIds = tagIds,
)
