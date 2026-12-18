package dev.imagh.pft.recurring.loan

import dev.imagh.pft.ledger.audit.AuditedWriter
import dev.imagh.pft.ledger.category.CategoryRepository
import dev.imagh.pft.ledger.category.SystemCategory
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.ledger.ids.Uuid7
import dev.imagh.pft.ledger.loan.Loan
import dev.imagh.pft.ledger.time.AnchoredDates
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.recurring.RecurringRule
import dev.imagh.pft.recurring.RecurringStores
import dev.imagh.pft.recurring.RecurringTemplateCheck
import dev.imagh.pft.recurring.RuleKind
import dev.imagh.pft.recurring.RuleReferences
import dev.imagh.pft.recurring.RuleStatus
import dev.imagh.pft.recurring.references
import dev.imagh.pft.recurring.requireStartNotTooOld
import dev.imagh.pft.recurring.schedule.Frequency
import dev.imagh.pft.recurring.schedule.RecurrenceSchedule
import java.time.LocalDate

/**
 * Writes a loan's EMI rule (slice F, plan FD10): the one recurring rule of kind [RuleKind.EMI] that
 * [dev.imagh.pft.recurring.RecurringService] refuses to create, edit, delete or restore (`ManagedByLoan`). A
 * concrete class beside it because `RecurringService` has no room for three more functions (detekt). **The app
 * does not call this directly**: [LoanScheduleService] does, inside the loan's own transaction, which is what
 * keeps a loan and its schedule in step.
 *
 * Each write is one [AuditedWriter] call, and the checks that precede it read only, so a refused call writes no
 * row and no audit entry. The check-then-write sequences are atomic only inside the caller's transaction
 * ([LoanScheduleService] opens it), the same as every other service that is composed.
 *
 * **What the schedule is** (a rule built from the loan; the user chooses only the [EmiSchedule]):
 * - name: the loan's display name; an EXPENSE of the loan's EMI amount from [EmiSchedule.accountId], in the
 *   system "Loan EMI" category, with no tags; MONTHLY, every 1, ACTIVE, in the chosen mode;
 * - **start date** `AnchoredDates.monthsFrom(firstEmiDate, emisBeforeTracking)`: the first EMI not yet paid, so a
 *   2019 loan with 80 EMIs paid starts this year, not in 2019;
 * - **anchor day** the loan's real day, kept when the start was clamped: a first EMI on the 29th to 31st whose
 *   start lands in a shorter month starts on that month's last day (31 Oct 2025 with 4 EMIs paid starts on
 *   28 Feb 2026), and the rule's [RecurringRule.anchorDay] is then the first EMI's day (31), so its dates are
 *   31 Mar, 30 Apr and so on, exactly the loan's own (`LoanProgress.lastEmiDate` agrees). It is null whenever the
 *   start is on the first EMI's day, which is every start that was not clamped, because the schedule refuses an
 *   anchor equal to its start's day (one form for one schedule);
 * - **count** `tenureMonths - emisBeforeTracking` EMIs, or none when the loan has no tenure.
 *
 * Nothing here logs or puts user text in an error (CLAUDE.md §3.7).
 *
 * @param writer the audited write path.
 * @param stores the rule and occurrence stores, held together as the recurring services take them; only the
 *   rules are used.
 * @param templateCheck validates the account a schedule points at.
 * @param categories where the Loan EMI category is found.
 * @param ids source of new rule ids.
 */
class EmiRuleWriter(
    private val writer: AuditedWriter,
    stores: RecurringStores,
    private val templateCheck: RecurringTemplateCheck,
    private val categories: CategoryRepository,
    private val ids: Uuid7,
) {
    private val rules = stores.rules

    /**
     * Creates [loan]'s EMI rule, ACTIVE, audited as a CREATE (MANUAL).
     *
     * @param today the date the "start at most 366 days back" limit is measured from.
     * @throws LedgerError.InvalidRange if the loan already has a live EMI rule, or the first EMI not yet paid is
     *   more than `RecurringLimits.MAX_PAST_START_DAYS` days before [today] (the user is asked to say how many
     *   EMIs were already paid), or the dates are outside years 1 to 9999.
     * @throws LedgerError.NotFound / [LedgerError.Deleted] / [LedgerError.Archived] for an account that cannot be
     *   used.
     * @throws IllegalStateException if the Loan EMI category is missing (first-run setup creates it): the call
     *   fails closed and writes nothing. The message names no value.
     */
    suspend fun create(
        loan: Loan,
        schedule: EmiSchedule,
        today: LocalDate,
    ): RecurringRule {
        val category =
            checkNotNull(categories.bySystemKey(SystemCategory.LOAN_EMI)) { "The Loan EMI category is missing" }
        val start = AnchoredDates.monthsFrom(loan.firstEmiDate, loan.emisBeforeTracking.toLong())
        val dates =
            RecurrenceSchedule(
                Frequency.MONTHLY,
                1,
                start,
                null,
                loan.scheduleCount(),
                anchorDay = loan.firstEmiDate.dayOfMonth.takeIf { it > start.dayOfMonth },
            ).validated()
        requireStartNotTooOld(dates, today)
        if (ofLoan(loan.meta.id).any { !it.meta.isDeleted }) throw LedgerError.InvalidRange()
        templateCheck.requireNew(
            TransactionType.EXPENSE,
            RuleReferences(schedule.accountId, null, category.meta.id, emptySet()),
        )
        return writer.create(rules, RecurringRuleId(ids.next())) { meta ->
            RecurringRule(
                meta = meta,
                name = loan.displayName,
                kind = RuleKind.EMI,
                type = TransactionType.EXPENSE,
                amount = loan.emiAmount,
                accountId = schedule.accountId,
                toAccountId = null,
                categoryId = category.meta.id,
                tagIds = emptySet(),
                frequency = dates.frequency,
                repeatEvery = dates.every,
                startDate = dates.start,
                endDate = null,
                maxCount = dates.maxCount,
                mode = schedule.mode,
                status = RuleStatus.ACTIVE,
                statusSince = null,
                loanId = loan.meta.id,
                anchorDay = dates.anchorDay,
            )
        }
    }

    /**
     * Brings [rule], [loan]'s EMI rule, in line with the loan and the chosen [schedule] in **one audited UPDATE**
     * of whichever of `name`, `amount`, `max_count`, `account_id` and `mode` changed; nothing changed writes
     * nothing. The account is checked live and unarchived only when it changes, so a rule whose account has since
     * been archived can still be re-synced. The start date, the anchor day, the category, the status and every
     * EMI already created are left alone.
     *
     * @throws IllegalArgumentException if [rule] is not [loan]'s EMI rule (a programming error; fixed message).
     * @throws LedgerError.NotFound / [LedgerError.Deleted] for a rule that is unknown or deleted.
     * @throws LedgerError.NotFound / [LedgerError.Deleted] / [LedgerError.Archived] for a **new** account that
     *   cannot be used.
     */
    suspend fun sync(
        rule: RecurringRule,
        loan: Loan,
        schedule: EmiSchedule,
    ): RecurringRule {
        require(rule.loanId == loan.meta.id) { "This is not the loan's EMI rule" }
        templateCheck.requireNew(
            TransactionType.EXPENSE,
            RuleReferences(schedule.accountId, null, rule.categoryId, rule.tagIds),
            rule.references(),
        )
        return writer.update(rules, rule.meta.id) {
            it.copy(
                name = loan.displayName,
                amount = loan.emiAmount,
                maxCount = loan.scheduleCount(),
                accountId = schedule.accountId,
                mode = schedule.mode,
            )
        }
    }

    /**
     * Deletes [rule] as a tombstone (audited DELETE); already deleted is a no-op. Its occurrences stay.
     *
     * @throws LedgerError.NotFound for an unknown rule.
     */
    suspend fun delete(rule: RecurringRule): RecurringRule = writer.delete(rules, rule.meta.id)

    /**
     * Brings a deleted [rule] back as it was (audited RESTORE); not deleted is a no-op.
     *
     * @throws LedgerError.NotFound for an unknown rule.
     */
    suspend fun restore(rule: RecurringRule): RecurringRule = writer.restore(rules, rule.meta.id)

    /**
     * Every EMI rule of loan [loanId], **deleted ones included**, sorted by id: at most one is live, and a deleted
     * one is a schedule the loan's delete tombstoned.
     */
    suspend fun ofLoan(loanId: LoanId): List<RecurringRule> = rules.rulesOfLoan(loanId).sortedBy { it.meta.id.value }
}

/** How many EMIs the schedule has: those the loan has left to pay when tracking began, or null with no tenure. */
private fun Loan.scheduleCount(): Int? = tenureMonths?.minus(emisBeforeTracking)
