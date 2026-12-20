package dev.imagh.pft.recurring

import dev.imagh.pft.ledger.audit.AuditedWriter
import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.ledger.ids.Uuid7
import dev.imagh.pft.ledger.tx.TransactionRunner
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.ledger.validation.Validation
import dev.imagh.pft.recurring.schedule.OccurrenceEngine
import java.time.LocalDate

/** The kind of record, for errors (never a name). */
private const val RULE = "recurring_rule"

/** An EMI rule is changed only through its loan (slice F, FD9): refuses it, naming nothing. */
private fun requireNotEmi(rule: RecurringRule) {
    if (rule.kind == RuleKind.EMI) throw LedgerError.ManagedByLoan()
}

/**
 * Recurring rules: create, edit, pause, resume, cancel, delete, restore and read (plan ED12). A concrete
 * service: it states the rules' rules and leaves the transaction, attribution and audit trail to
 * [AuditedWriter]. Catch-up, confirm and skip are [RecurringCatchUp]'s work and the lists are
 * [RecurringOverview]'s.
 *
 * **Rules** (each is checked before anything is written, so a refused call writes no row and no audit entry,
 * and each reference check runs in the same transaction as the write it guards):
 * - a required, trimmed name of at most 100 characters; **names are not unique**;
 * - a positive amount within the ledger's maximum; a valid schedule whose first date is at most
 *   [RecurringLimits.MAX_PAST_START_DAYS] days before today (a new rule only);
 * - a subscription is an expense; a transfer has a destination other than its source and no category; any
 *   other type has no destination;
 * - references are checked **only where they change** ([RecurringTemplateCheck], plan ED11): a new account,
 *   category or tag must be live and unarchived; one the rule already had may stay however its state has since
 *   changed, so an edit never makes the user fix a field they did not touch.
 *
 * **EMI rules** (slice F, plan FD9) belong to their loan: [create], [edit], [delete] and [restore] refuse one
 * with `LedgerError.ManagedByLoan` (no row, no audit entry), so only the loan's own writer changes it. [pause],
 * [resume] and [cancel] still work on it.
 *
 * **Edit.** The kind, type, frequency, "every" and first date, and the status, never change. An edit audits
 * only the fields that changed, and one that changes nothing writes nothing.
 *
 * **Status.** [pause], [cancel] and [resume] are each an audited UPDATE of `status` and `status_since`, and a
 * repeat of the state a rule is already in writes nothing. Resuming also records the dates inside the pause as
 * skipped, in the same transaction (its KDoc has the rule).
 *
 * **Lifecycle.** Delete is a tombstone and [restore] undoes it, each idempotent and audited. A restore does
 * not look at the references (ED11 allows an unusable one), and delete and restore never touch a rule's
 * occurrences.
 *
 * Nothing here logs or puts user text in an error (CLAUDE.md §3.7).
 *
 * @param runner the transaction the check-then-write sequences run in.
 * @param writer the audited write path.
 * @param stores the rule and occurrence stores, held together to keep the constructor small.
 * @param templateCheck validates the accounts, category and tags a rule points at.
 * @param ids source of new rule ids.
 */
class RecurringService(
    private val runner: TransactionRunner,
    private val writer: AuditedWriter,
    stores: RecurringStores,
    private val templateCheck: RecurringTemplateCheck,
    private val ids: Uuid7,
) {
    private val rules = stores.rules
    private val occurrences = stores.occurrences

    /**
     * Creates the rule [draft] describes, ACTIVE, audited as a CREATE.
     *
     * @param today the date the first-date limit is measured from.
     * @throws LedgerError.BlankName / [LedgerError.NameTooLong] for the name.
     * @throws LedgerError.AmountNotPositive / [LedgerError.AmountTooLarge] for the amount.
     * @throws LedgerError.ManagedByLoan for an EMI draft.
     * @throws LedgerError.KindMismatch for a subscription that is not an expense, or a category of the wrong kind.
     * @throws LedgerError.SameAccount / [LedgerError.TransferCannotBeItemised] / [LedgerError.InvalidRange] for
     *   the shape of the accounts and category, and for the schedule or a first date that is too old.
     * @throws LedgerError.NotFound / [LedgerError.Deleted] / [LedgerError.Archived] for an account, category or
     *   tag that cannot be used.
     * @throws LedgerError.NotInitialised before first-run setup.
     */
    suspend fun create(
        draft: RecurringRuleDraft,
        today: LocalDate,
    ): RecurringRule {
        val valid = draft.validated(today)
        return runner.inTransaction {
            templateCheck.requireNew(valid.type, valid.references())
            writer.create(rules, RecurringRuleId(ids.next())) { meta -> valid.toRule(meta) }
        }
    }

    /**
     * Applies [edit] to rule [id] and audits an UPDATE with the changed fields; an edit that changes nothing
     * writes nothing. Works on a paused or cancelled rule.
     *
     * @throws LedgerError.NotFound / [LedgerError.Deleted] for an unknown or deleted rule.
     * @throws LedgerError.ManagedByLoan for an EMI rule.
     * @throws LedgerError.BlankName / [LedgerError.NameTooLong] / [LedgerError.AmountNotPositive] /
     *   [LedgerError.AmountTooLarge] / [LedgerError.SameAccount] / [LedgerError.TransferCannotBeItemised] /
     *   [LedgerError.InvalidRange] for the values.
     * @throws LedgerError.NotFound / [LedgerError.Deleted] / [LedgerError.Archived] /
     *   [LedgerError.KindMismatch] for an account, category or tag being **added or changed** that cannot be used.
     */
    suspend fun edit(
        id: RecurringRuleId,
        edit: RecurringRuleEdit,
    ): RecurringRule =
        runner.inTransaction {
            val old = Validation.requireNotDeleted(rules.get(id), RULE)
            requireNotEmi(old)
            val valid = edit.validated(old)
            templateCheck.requireNew(old.type, valid.references(), old.references())
            writer.update(rules, id) { it.applying(valid) }
        }

    /**
     * Puts an ACTIVE rule on hold since [today] (audited UPDATE of `status` and `status_since`). Dates up to
     * and including [today] are still processed by catch-up; nothing falls due after it until [resume].
     * Already paused: a no-op that keeps the first pause date.
     *
     * @throws LedgerError.NotFound / [LedgerError.Deleted] for an unknown or deleted rule.
     * @throws LedgerError.InvalidRange for a cancelled rule, which is resumed rather than paused.
     */
    suspend fun pause(
        id: RecurringRuleId,
        today: LocalDate,
    ): RecurringRule =
        runner.inTransaction {
            val rule = Validation.requireNotDeleted(rules.get(id), RULE)
            when (rule.status) {
                RuleStatus.PAUSED -> rule
                RuleStatus.CANCELLED -> throw LedgerError.InvalidRange()
                RuleStatus.ACTIVE -> setStatus(id, RuleStatus.PAUSED, today)
            }
        }

    /**
     * Stops a rule for good, since [today] (audited UPDATE of `status` and `status_since`). A paused rule keeps
     * the date it was paused, because nothing after it was ever due. Already cancelled: a no-op that keeps the
     * first date. A cancelled rule can still be resumed (re-subscribing).
     *
     * @throws LedgerError.NotFound / [LedgerError.Deleted] for an unknown or deleted rule.
     */
    suspend fun cancel(
        id: RecurringRuleId,
        today: LocalDate,
    ): RecurringRule =
        runner.inTransaction {
            val rule = Validation.requireNotDeleted(rules.get(id), RULE)
            when (rule.status) {
                RuleStatus.CANCELLED -> rule
                RuleStatus.PAUSED -> setStatus(id, RuleStatus.CANCELLED, rule.statusSince)
                RuleStatus.ACTIVE -> setStatus(id, RuleStatus.CANCELLED, today)
            }
        }

    /**
     * Makes a PAUSED or CANCELLED rule ACTIVE again (audited UPDATE) and, **in the same transaction**, records
     * every due date strictly after the day it stopped and strictly before [today] that has no occurrence as
     * SKIPPED (audited as the user, one entry each), so the pause is visible and nothing is silently dropped or
     * back-filled (plan ED10, §12 Q7). Dates a row already covers are left alone; dates past the rule's end
     * date or count are not due and get no row. [today]'s own date, if due, is left to the next catch-up, and
     * so is the day the rule stopped (catch-up had already handled it). Already active: a no-op.
     *
     * @throws LedgerError.NotFound / [LedgerError.Deleted] for an unknown or deleted rule.
     */
    suspend fun resume(
        id: RecurringRuleId,
        today: LocalDate,
    ): RecurringRule =
        runner.inTransaction {
            val rule = Validation.requireNotDeleted(rules.get(id), RULE)
            val stoppedOn = rule.statusSince // set exactly when the rule is not active (RecurringRule's init)
            if (stoppedOn == null) {
                rule
            } else {
                val handled = occurrences.forRule(id).map { it.dueDate }.toSet()
                val resumed = setStatus(id, RuleStatus.ACTIVE, null)
                val missing =
                    OccurrenceEngine.dueDates(rule.schedule, stoppedOn.plusDays(1), today.minusDays(1)) - handled
                for (date in missing) {
                    writer.create(occurrences, RecurringIds.occurrence(id, date)) {
                        Occurrence(it, id, date, OccurrenceState.SKIPPED, null)
                    }
                }
                resumed
            }
        }

    /**
     * Deletes rule [id] as a tombstone (audited DELETE); already deleted is a no-op. Its occurrences stay.
     *
     * @throws LedgerError.NotFound for an unknown rule.
     * @throws LedgerError.ManagedByLoan for an EMI rule, deleted or not.
     */
    suspend fun delete(id: RecurringRuleId): RecurringRule =
        runner.inTransaction {
            rules.get(id)?.let(::requireNotEmi)
            writer.delete(rules, id)
        }

    /**
     * Brings a deleted rule back (audited RESTORE); not deleted is a no-op. It comes back as it was.
     *
     * @throws LedgerError.NotFound for an unknown rule.
     * @throws LedgerError.ManagedByLoan for an EMI rule, deleted or not.
     */
    suspend fun restore(id: RecurringRuleId): RecurringRule =
        runner.inTransaction {
            rules.get(id)?.let(::requireNotEmi)
            writer.restore(rules, id)
        }

    /** Rule [id], whatever its status, or null if there is no such rule or it is deleted. */
    suspend fun get(id: RecurringRuleId): RecurringRule? = rules.getLive(id)

    /** One audited UPDATE of the rule's status and the date it began. */
    private suspend fun setStatus(
        id: RecurringRuleId,
        status: RuleStatus,
        since: LocalDate?,
    ): RecurringRule = writer.update(rules, id) { it.copy(status = status, statusSince = since) }
}
