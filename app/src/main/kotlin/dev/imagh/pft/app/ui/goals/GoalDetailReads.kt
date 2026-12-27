package dev.imagh.pft.app.ui.goals

import dev.imagh.pft.app.ui.transactions.NameLookups
import dev.imagh.pft.ledger.goal.GoalOverview
import dev.imagh.pft.ledger.ids.GoalId
import dev.imagh.pft.ledger.query.LedgerEntry
import dev.imagh.pft.ledger.transaction.LedgerTransaction
import dev.imagh.pft.ledger.transaction.TransactionService
import dev.imagh.pft.ledger.transaction.TransferService
import dev.imagh.pft.ledger.tx.TransactionRunner
import java.time.LocalDate

/**
 * What the goal detail reads (slice G5c, plan GD7), in **one transaction**, so the goal, its progress, its
 * contributions, the names a row points at and the audit rows behind the History all come from one moment. Reads
 * only: nothing is written or logged.
 *
 * @param runner runs the whole read as one transaction.
 * @param goals core's detail of a goal: its progress, its newest contributions and how many it has.
 * @param transactions gives a contribution its lines, which a row needs.
 * @param transfers gives a transfer contribution (its incoming leg) both legs, so it is one row.
 * @param history the audit rows of the goal and the names they point at (the History section, G5d). Read only once
 *   the goal is found, so an id that names no live goal reads nothing from the audit trail.
 * @param names every account, category and tag a row can point at, archived ones included.
 */
internal class GoalDetailReads(
    private val runner: TransactionRunner,
    private val goals: GoalOverview,
    private val transactions: TransactionService,
    private val transfers: TransferService,
    private val history: GoalHistorySource,
    private val names: suspend () -> NameLookups,
) {
    /**
     * Goal [id], active or archived, as of [today], or null when there is no such live goal. A goal whose rows are
     * corrupt (half a transfer) is not caught: it fails loudly, as on the list.
     */
    suspend fun read(
        id: GoalId,
        today: LocalDate,
    ): GoalDetailRead? =
        runner.inTransaction {
            goals.detail(id, today)?.let { detail ->
                GoalDetailRead(
                    detail = detail,
                    contributions = detail.contributions.mapNotNull { entryOf(it) },
                    names = names(),
                    history = history.read(id),
                )
            }
        }

    /** The row's entry for [contribution]; null if it is gone, which cannot happen within one read. */
    private suspend fun entryOf(contribution: LedgerTransaction): LedgerEntry? {
        val group = contribution.transferGroupId
        return if (group == null) {
            transactions.get(contribution.meta.id)?.let { LedgerEntry.Single(it.transaction, it.lines) }
        } else {
            transfers.get(group)?.let { LedgerEntry.Transfer(it.out.transaction, it.into.transaction) }
        }
    }
}
