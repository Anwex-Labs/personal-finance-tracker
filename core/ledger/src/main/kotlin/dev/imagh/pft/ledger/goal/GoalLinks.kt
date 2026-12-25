package dev.imagh.pft.ledger.goal

import dev.imagh.pft.ledger.audit.AuditedWriter
import dev.imagh.pft.ledger.ids.GoalId
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.ledger.transaction.LedgerTransaction
import dev.imagh.pft.ledger.transaction.TransactionRepository
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.asTransferLegs
import dev.imagh.pft.ledger.tx.TransactionRunner
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.ledger.validation.Validation

/**
 * Makes a transaction a contribution to a goal, or stops it being one (PRD G-2; slice G plan GD4, GD5). The
 * **only writer** of `goal_id`: [dev.imagh.pft.ledger.transaction.TransactionService] and
 * [dev.imagh.pft.ledger.transaction.TransferService] keep whatever they find there, and nothing else writes it.
 * A concrete class, not an interface (one implementation; GD14).
 *
 * **Which row holds the link.** An expense or income holds its own. A transfer counts once, so its link lives on
 * the **incoming leg only**: either leg's id may be given, and the incoming leg is the one written and returned.
 *
 * **One audited UPDATE** of that row (entity `ledger_transaction`) per call, changing `goal_id` and nothing
 * else: the amount, the lines, the payment facts and the loan fields are untouched, so the sum invariant is not
 * in play. A call that changes nothing writes nothing. Finding the row, checking it and writing it share one
 * transaction.
 *
 * **Rules** (checked in this order before anything is written; a refused call writes no row and no audit entry):
 * - the transaction is live: [LedgerError.NotFound], or [LedgerError.Deleted] (`ledger_transaction`);
 * - ([link] only) it is not a purchase converted into a loan, which has left every ledger sum:
 *   [LedgerError.LoanLinked]. A loan's EMI may be a contribution;
 * - ([link] only) the goal is live and not archived: [LedgerError.NotFound], [LedgerError.Deleted] or
 *   [LedgerError.Archived] (`goal`), even when the transaction already contributes to it;
 * - the same goal again is a no-op; another goal **moves** the link; [unlink] of an unlinked transaction is a
 *   no-op. [unlink] does not read the goal, so it works when the goal is deleted or archived.
 *
 * A transfer whose group is not exactly one outgoing and one incoming leg fails closed with
 * [IllegalStateException] (a fixed message), writing nothing. Nothing here logs or puts user text in an error
 * (CLAUDE.md §3.7).
 *
 * @param runner makes the reads, the checks and the write one transaction.
 * @param writer the audited write path.
 * @param transactions the transaction store.
 * @param goals the goal store, to check the goal.
 */
class GoalLinks(
    private val runner: TransactionRunner,
    private val writer: AuditedWriter,
    private val transactions: TransactionRepository,
    private val goals: GoalRepository,
) {
    /**
     * Makes transaction [transactionId] a contribution to goal [goalId] (audited UPDATE of `goal_id`); of that
     * goal already: a no-op; of another goal: moved to this one.
     *
     * @return the row that holds the link, as now stored: for a transfer, its incoming leg.
     * @throws LedgerError.NotFound / [LedgerError.Deleted] for an unknown or deleted transaction or goal.
     * @throws LedgerError.LoanLinked if it is a converted purchase.
     * @throws LedgerError.Archived if the goal is archived.
     */
    suspend fun link(
        transactionId: TransactionId,
        goalId: GoalId,
    ): LedgerTransaction =
        runner.inTransaction {
            val row = carrierOf(transactionId)
            if (row.neutralisedByLoanId != null) throw LedgerError.LoanLinked()
            Validation.requireLive(goals.get(goalId), goals.entityType)
            writer.update(transactions, row.meta.id) { it.copy(goalId = goalId) }
        }

    /**
     * Stops transaction [transactionId] being a goal contribution (audited UPDATE); one that is not a
     * contribution is a no-op. For a transfer, either leg's id clears the incoming leg's link.
     *
     * @return the row that held the link, as now stored: for a transfer, its incoming leg.
     * @throws LedgerError.NotFound / [LedgerError.Deleted] for an unknown or deleted transaction.
     */
    suspend fun unlink(transactionId: TransactionId): LedgerTransaction =
        runner.inTransaction {
            writer.update(transactions, carrierOf(transactionId).meta.id) { it.copy(goalId = null) }
        }

    /**
     * The row that holds the goal link of the live transaction [id]: itself, or a transfer's incoming leg. A
     * transfer with either leg deleted although its pair is not (corrupt) is [LedgerError.Deleted], whichever
     * leg is given.
     */
    private suspend fun carrierOf(id: TransactionId): LedgerTransaction {
        val given = Validation.requireNotDeleted(transactions.get(id), transactions.entityType)
        if (given.type != TransactionType.TRANSFER) return given
        val (outgoing, incoming) =
            given.transferGroupId
                ?.let { transactions.legsOfGroup(it) }
                .orEmpty()
                .asTransferLegs()
        Validation.requireNotDeleted(outgoing, transactions.entityType)
        return Validation.requireNotDeleted(incoming, transactions.entityType)
    }
}
