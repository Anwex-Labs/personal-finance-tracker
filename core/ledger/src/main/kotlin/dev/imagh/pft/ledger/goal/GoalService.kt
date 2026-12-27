package dev.imagh.pft.ledger.goal

import dev.imagh.pft.ledger.audit.AuditedWriter
import dev.imagh.pft.ledger.ids.GoalId
import dev.imagh.pft.ledger.ids.Uuid7
import dev.imagh.pft.ledger.tx.TransactionRunner
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.ledger.validation.Validation

/** What errors call a goal. Never its name. */
private const val GOAL = "goal"

/**
 * Goals: create, edit, archive, unarchive, delete, restore and read one. A concrete service: it states the goal's
 * rules and leaves attribution and the audit trail to [AuditedWriter]. Seven functions only.
 *
 * **Rules** (checked before anything is written, so a refused call writes no row and no audit entry): see
 * [GoalDraft.validated], and the name is unique among the goals that are not deleted, **archived ones
 * included**, compared by [Validation.nameKey]; a goal may keep or re-case its own name. A deleted goal frees
 * its name, so [restore] checks it again. The check and the write it guards share one transaction.
 *
 * **Lifecycle.** A goal is archived ([archive]) and unarchived ([unarchive]); delete is a tombstone and
 * [restore] undoes it (INT-3). Each call is idempotent and audited; one that changes nothing writes nothing.
 * **No call touches a linked transaction**: the contributions of an archived or deleted goal keep their link.
 *
 * Nothing here logs or puts user text in an error (CLAUDE.md §3.7).
 *
 * @param runner makes the name check and the write one transaction.
 * @param writer the audited write path.
 * @param goals the goal store.
 * @param ids source of new goal ids.
 */
class GoalService(
    private val runner: TransactionRunner,
    private val writer: AuditedWriter,
    private val goals: GoalRepository,
    private val ids: Uuid7,
) {
    /**
     * Creates a goal from [draft] and audits a CREATE.
     *
     * @throws LedgerError for any refusal listed on [GoalDraft.validated]; nothing is written.
     * @throws LedgerError.DuplicateName if a goal that is not deleted has the name.
     * @throws LedgerError.NotInitialised before first-run setup.
     */
    suspend fun create(draft: GoalDraft): Goal {
        val valid = draft.validated()
        return runner.inTransaction {
            requireNameFree(valid.name, except = null)
            writer.create(goals, GoalId(ids.next())) { meta ->
                Goal(meta, valid.name, valid.targetAmount, valid.targetDate, valid.savedBeforeTracking)
            }
        }
    }

    /**
     * Replaces the parts of goal [id] with [edit] and audits an UPDATE listing only the fields that changed; an
     * edit that changes nothing writes nothing. Works on an archived goal.
     *
     * @throws LedgerError.NotFound / [LedgerError.Deleted] for an unknown or deleted goal.
     * @throws LedgerError for any refusal listed on [GoalDraft.validated]; nothing is written.
     * @throws LedgerError.DuplicateName if another goal that is not deleted has the name.
     */
    suspend fun edit(
        id: GoalId,
        edit: GoalEdit,
    ): Goal =
        runner.inTransaction {
            Validation.requireNotDeleted(goals.get(id), GOAL)
            val valid = edit.validated()
            requireNameFree(valid.name, except = id)
            writer.update(goals, id) { it.applying(valid) }
        }

    /**
     * Archives goal [id] (audited ARCHIVE): it keeps its name and its contributions. Already archived is a
     * no-op.
     *
     * @throws LedgerError.NotFound / [LedgerError.Deleted] for an unknown or deleted goal.
     */
    suspend fun archive(id: GoalId): Goal = writer.archive(goals, id)

    /**
     * Makes archived goal [id] active again (audited UNARCHIVE); not archived is a no-op.
     *
     * @throws LedgerError.NotFound / [LedgerError.Deleted] for an unknown or deleted goal.
     */
    suspend fun unarchive(id: GoalId): Goal = writer.unarchive(goals, id)

    /**
     * Deletes goal [id] as a tombstone (audited DELETE); already deleted is a no-op. Linked transactions are not
     * touched.
     *
     * @throws LedgerError.NotFound for an unknown goal.
     */
    suspend fun delete(id: GoalId): Goal = writer.delete(goals, id)

    /**
     * Brings a deleted goal back (audited RESTORE), archived or not as it was; not deleted is a no-op.
     *
     * @throws LedgerError.DuplicateName if another goal has taken its name since.
     * @throws LedgerError.NotFound for an unknown goal.
     */
    suspend fun restore(id: GoalId): Goal =
        runner.inTransaction {
            // A goal that is not deleted holds its name alone, so checking it too cannot refuse.
            goals.get(id)?.let { requireNameFree(it.name, except = id) }
            writer.restore(goals, id)
        }

    /** The goal [id], active or archived, or null if it is unknown or deleted. */
    suspend fun get(id: GoalId): Goal? = goals.getLive(id)

    private suspend fun requireNameFree(
        name: String,
        except: GoalId?,
    ) = Validation.requireNameFree(goals.allLive(), name, except, GOAL, Goal::name)
}
