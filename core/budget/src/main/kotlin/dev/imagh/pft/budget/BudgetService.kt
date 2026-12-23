package dev.imagh.pft.budget

import dev.imagh.pft.budget.period.PeriodCalculator
import dev.imagh.pft.budget.scope.BudgetScopeCheck
import dev.imagh.pft.ledger.audit.AuditedWriter
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.ids.BudgetRevisionId
import dev.imagh.pft.ledger.ids.NameBasedId
import dev.imagh.pft.ledger.ids.Uuid7
import dev.imagh.pft.ledger.settings.SettingsService
import dev.imagh.pft.ledger.tx.TransactionRunner
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.ledger.validation.Validation
import dev.imagh.pft.money.Paise
import java.time.LocalDate

/** The kind of record, for errors (never a name). */
private const val BUDGET = "budget"

/**
 * Budgets: create, edit, archive, unarchive, delete, restore, read, list and pin to Home (plan BD4). A concrete
 * service: it states the budgets' rules and leaves the transaction, attribution and audit trail to
 * [AuditedWriter]. Spending, progress and history are read by a separate service (step D2c).
 *
 * **Rules** (each is checked before anything is written, so a refused call changes nothing, and each
 * check runs in the same transaction as the write it guards):
 * - a required, trimmed name of at most 100 characters, unique among live budgets ignoring case
 *   ([Validation.nameKey]) or [LedgerError.DuplicateName]; archived budgets hold their name, deleted ones
 *   do not, and [restore] checks again;
 * - a positive limit within the ledger's maximum amount; an alert threshold of 1 to 10,000 basis points;
 *   at most [BudgetLimits.MAX_SCOPE_ITEMS] scope ids;
 * - an AUTO budget's scope references are checked **only where they change** ([BudgetScopeCheck]): a new
 *   category or tag must be live, unarchived and (for a category) an expense one; one already in the
 *   scope may stay however its state has since changed. A MANUAL budget has no scope and none is accepted.
 *
 * **Limits.** A budget's limit is a dated [BudgetRevision] (B-4). Create writes revision 1 on the anchor.
 * An edit that changes the limit writes the revision for the start of the **shown period** (the period
 * containing `today`, else the first), inserting it or, if that period already has one, updating it, so
 * earlier periods keep the limit they had. For CUSTOM and NONE budgets there is one period, so an edit
 * always updates revision 1 and the old limit stays visible in its audit entry (BD6).
 *
 * **Lifecycle.** Archive hides a budget from new use but keeps it; delete is a tombstone that leaves its
 * revisions as they are, and [restore] undoes it. Each is idempotent and audited.
 *
 * **Home pins (BD17, Q12).** The budgets shown on Home are the audited setting
 * [BudgetSettingKeys.HOME_BUDGET_IDS], set with [setShownOnHome] (at most [BudgetSettingKeys.MAX_HOME_BUDGETS],
 * in pin order). [archive] and [delete] drop the budget from it **in the same transaction**, so Home never keeps
 * a card for a budget that is gone; [unarchive] and [restore] do not pin it again (the owner pins on purpose).
 * Each change writes one `app_setting` row through [SettingsService], which audits it.
 *
 * Nothing here logs or puts user text in an error (CLAUDE.md §3.7): [LedgerError.DuplicateName] names the
 * kind of record (`budget`), never the name.
 *
 * @param runner the transaction the check-then-write sequences run in.
 * @param writer the audited write path.
 * @param stores the budget and limit-revision stores, held together to keep the constructor within detekt's limit.
 * @param scopeCheck validates the categories and tags a scope adds.
 * @param settings the audited settings, for the Home pin list.
 * @param ids source of new budget ids.
 */
class BudgetService(
    private val runner: TransactionRunner,
    private val writer: AuditedWriter,
    stores: BudgetStores,
    private val scopeCheck: BudgetScopeCheck,
    private val settings: SettingsService,
    private val ids: Uuid7,
) {
    private val budgets = stores.budgets
    private val revisions = stores.revisions

    /**
     * Creates the budget [draft] describes and its revision 1 (effective from the anchor), each audited
     * as a CREATE.
     *
     * @throws LedgerError.BlankName / [LedgerError.NameTooLong] for the name.
     * @throws LedgerError.AmountNotPositive / [LedgerError.AmountTooLarge] for the limit.
     * @throws LedgerError.InvalidRange for the threshold or the size of the scope.
     * @throws LedgerError.DuplicateName if a live budget (archived included) has this name.
     * @throws LedgerError.NotFound / [LedgerError.Deleted] / [LedgerError.Archived] /
     *   [LedgerError.KindMismatch] for a scope reference that cannot be used.
     * @throws LedgerError.NotInitialised before first-run setup.
     */
    suspend fun create(draft: BudgetDraft): Budget {
        val valid = draft.validated()
        return runner.inTransaction {
            Validation.requireNameFree(budgets.allLive(), valid.name, null, BUDGET, Budget::name)
            valid.counting.scope?.let { scopeCheck.requireValid(BudgetScope(), it) }
            val budget =
                writer.create(budgets, BudgetId(ids.next())) { meta ->
                    Budget(meta, valid.name, valid.schedule, valid.counting, valid.alertThresholdBps)
                }
            writer.writeRevision(revisions, budget.meta.id, PeriodCalculator.first(valid.schedule).start, valid.limit)
            budget
        }
    }

    /**
     * Applies [edit] to budget [id] and audits an UPDATE with the changed fields; an edit that changes
     * nothing writes nothing. A changed limit is written as the revision for the start of the period shown
     * on [today] (see the class comment); a name-only edit writes no revision. Works on an archived budget.
     *
     * @throws LedgerError.NotFound / [LedgerError.Deleted] for an unknown or deleted budget.
     * @throws LedgerError.BlankName / [LedgerError.NameTooLong] / [LedgerError.AmountNotPositive] /
     *   [LedgerError.AmountTooLarge] for the values.
     * @throws LedgerError.InvalidRange for the threshold, the size of the scope, a scope on a MANUAL budget
     *   or no scope on an AUTO one.
     * @throws LedgerError.DuplicateName if another live budget has the name (a case-only change to its own
     *   name is fine).
     * @throws LedgerError.NotFound / [LedgerError.Deleted] / [LedgerError.Archived] /
     *   [LedgerError.KindMismatch] for a scope reference being **added** that cannot be used.
     */
    suspend fun edit(
        id: BudgetId,
        edit: BudgetEdit,
        today: LocalDate,
    ): Budget =
        runner.inTransaction {
            val old = Validation.requireNotDeleted(budgets.get(id), BUDGET)
            val valid = edit.validated(old.countingMode)
            Validation.requireNameFree(budgets.allLive(), valid.name, id, BUDGET, Budget::name)
            valid.scope?.let { scopeCheck.requireValid(old.scope ?: BudgetScope(), it) }
            val updated = writer.update(budgets, id) { it.applying(valid) }
            val shownStart = PeriodCalculator.shown(old.schedule, today).start
            if (valid.limit != Revisions.limitFor(revisions.forBudget(id), shownStart)) {
                writer.writeRevision(revisions, id, shownStart, valid.limit)
            }
            updated
        }

    /**
     * Archives budget [id] (audited ARCHIVE): it keeps its name and history but drops out of
     * [assignable] and off Home (its pin, if any, is removed in the same transaction). Already archived is a no-op.
     *
     * @throws LedgerError.NotFound / [LedgerError.Deleted] for an unknown or deleted budget.
     */
    suspend fun archive(id: BudgetId): Budget =
        runner.inTransaction { writer.archive(budgets, id).also { settings.removePin(id) } }

    /** Makes archived budget [id] active again (audited UNARCHIVE); not archived is a no-op. */
    suspend fun unarchive(id: BudgetId): Budget = writer.unarchive(budgets, id)

    /**
     * Deletes budget [id] as a tombstone (audited DELETE); already deleted is a no-op. Its revisions are
     * left as they are, and its Home pin, if any, is removed in the same transaction.
     *
     * @throws LedgerError.NotFound for an unknown budget.
     */
    suspend fun delete(id: BudgetId): Budget =
        runner.inTransaction { writer.delete(budgets, id).also { settings.removePin(id) } }

    /**
     * Brings a deleted budget back (audited RESTORE); not deleted is a no-op. It comes back as it was,
     * archived or not.
     *
     * @throws LedgerError.DuplicateName if a live budget has taken its name since.
     * @throws LedgerError.NotFound for an unknown budget.
     */
    suspend fun restore(id: BudgetId): Budget =
        runner.inTransaction {
            val budget = budgets.get(id)
            if (budget != null && budget.meta.isDeleted) {
                Validation.requireNameFree(budgets.allLive(), budget.name, id, BUDGET, Budget::name)
            }
            writer.restore(budgets, id)
        }

    /**
     * Budget [id] with its limit for the period shown on [today] (the period containing it, else the
     * first), or null if there is no such budget or it is deleted. An archived budget is returned.
     *
     * @throws IllegalStateException if the budget has no live revision for that period (stored data is
     *   inconsistent; the message carries no content).
     */
    suspend fun get(
        id: BudgetId,
        today: LocalDate,
    ): BudgetWithLimit? =
        runner.inTransaction {
            budgets.getLive(id)?.let { budget ->
                val shownStart = PeriodCalculator.shown(budget.schedule, today).start
                BudgetWithLimit(budget, Revisions.limitFor(revisions.forBudget(id), shownStart))
            }
        }

    /**
     * The live budgets split into active and archived: overall budgets first, then by name ignoring case,
     * then by id (a total order that never depends on what the repository returned, plan BD9).
     */
    suspend fun lists(): BudgetLists {
        val (archived, active) = budgets.allLive().sortedWith(BUDGET_ORDER).partition { it.meta.isArchived }
        return BudgetLists(active, archived)
    }

    /**
     * The budgets the transaction form offers for a transaction dated [date] (plan BD16): active (neither
     * archived nor deleted) MANUAL budgets that have a period containing [date], in the order of [lists].
     * A monthly or yearly budget anchored after [date], and a CUSTOM one that ended before it, are absent;
     * a NONE budget contains every date on or after its anchor.
     */
    suspend fun assignable(date: LocalDate): List<Budget> =
        budgets
            .allLive()
            .filter {
                it.meta.isActive &&
                    it.countingMode == CountingMode.MANUAL &&
                    PeriodCalculator.containing(it.schedule, date) != null
            }.sortedWith(BUDGET_ORDER)

    /**
     * Pins budget [id] to Home ([shown] true: appended to the end of the pin list) or removes it from there
     * (false: only that budget goes; the others keep their order). Pinning an already pinned budget and
     * unpinning one that is not pinned change nothing and write no audit row; a real change writes one audited
     * `app_setting` row. An unpin does not look at the budget, so a stale pin (an id that names nothing) can be
     * cleaned up. The stored list is untrusted text, read with [BudgetSettingKeys.parseHomeIds].
     *
     * @throws LedgerError.NotFound / [LedgerError.Deleted] / [LedgerError.Archived] when pinning an unknown,
     *   deleted or archived budget (Home never shows an archived one).
     * @throws LedgerError.InvalidRange when pinning would make a seventh pin
     *   ([BudgetSettingKeys.MAX_HOME_BUDGETS]); nothing is written.
     * @throws LedgerError.NotInitialised before first-run setup.
     */
    suspend fun setShownOnHome(
        id: BudgetId,
        shown: Boolean,
    ) {
        runner.inTransaction {
            val pinned = settings.pinned()
            when {
                (id in pinned) == shown -> Unit
                shown -> {
                    requirePinnable(budgets, id)
                    if (pinned.size >= BudgetSettingKeys.MAX_HOME_BUDGETS) throw LedgerError.InvalidRange()
                    settings.writePins(pinned + id)
                }
                else -> settings.writePins(pinned - id)
            }
        }
    }
}

/** The pinned budget ids, read strictly from the untrusted setting text. */
private suspend fun SettingsService.pinned(): List<BudgetId> =
    BudgetSettingKeys.parseHomeIds(get(BudgetSettingKeys.HOME_BUDGET_IDS))

/** Writes [ids] as the pin list: one audited setting row, or nothing if the text is unchanged. */
private suspend fun SettingsService.writePins(ids: List<BudgetId>) =
    set(BudgetSettingKeys.HOME_BUDGET_IDS, BudgetSettingKeys.formatHomeIds(ids))

/** Drops [id] from the pin list if it is there; reads and writes nothing more when it is not. */
private suspend fun SettingsService.removePin(id: BudgetId) {
    val pinned = pinned()
    if (id in pinned) writePins(pinned - id)
}

/** Refuses a budget that does not exist (`NotFound`), is deleted (`Deleted`) or is archived (`Archived`). */
private suspend fun requirePinnable(
    budgets: BudgetRepository,
    id: BudgetId,
) {
    if (Validation.requireNotDeleted(budgets.get(id), BUDGET).meta.isArchived) throw LedgerError.Archived(BUDGET)
}

/**
 * Writes the limit revision of [budgetId] effective from [from]: inserts it, or, if the budget already has
 * one for that date (same deterministic id, plan BD6), updates its limit.
 */
private suspend fun AuditedWriter.writeRevision(
    revisions: BudgetRevisionRepository,
    budgetId: BudgetId,
    from: LocalDate,
    limit: Paise,
) {
    val id = BudgetRevisionId(NameBasedId.of("budget-revision", budgetId.value, from.toString()))
    if (revisions.get(id) == null) {
        create(revisions, id) { meta -> BudgetRevision(meta, budgetId, from, limit) }
    } else {
        update(revisions, id) { it.copy(limitAmount = limit) }
    }
}
