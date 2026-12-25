package dev.imagh.pft.ledger.goal

import dev.imagh.pft.ledger.ids.GoalId
import dev.imagh.pft.ledger.transaction.LedgerTransaction
import dev.imagh.pft.ledger.transaction.TransactionRepository
import dev.imagh.pft.ledger.tx.TransactionRunner
import dev.imagh.pft.ledger.validation.Validation
import java.time.LocalDate

/**
 * The reads behind the Goals list and a goal's detail (plan GD7). Each is one transaction, so a screen sees one
 * consistent moment, and **none writes anything**. What is saved is never stored (INT-6): [GoalProgress] counts
 * the live transactions linked to each goal at the time of the read, so a deleted contribution drops out and a
 * restored one returns. A deleted goal is on no list and has no detail; an archived one is on its own list and
 * has a detail.
 *
 * The list reads each goal's links in turn (one query per goal), as the loan list does: a household has a
 * handful of goals.
 *
 * Every order ends in an id, so equal names and equal moments never reorder between reads. Nothing here logs or
 * puts user text in an error (CLAUDE.md §3.7).
 *
 * @param runner the transaction each read runs in.
 * @param goals the goal store.
 * @param transactions the transaction store, read through [TransactionRepository.linkedToGoal].
 */
class GoalOverview(
    private val runner: TransactionRunner,
    private val goals: GoalRepository,
    private val transactions: TransactionRepository,
) {
    /**
     * The active and the archived goals, each with its progress.
     *
     * @param today the day progress is worked out for.
     * @throws ArithmeticException if a goal's sum does not fit in a `Long`.
     */
    suspend fun lists(today: LocalDate): GoalLists =
        runner.inTransaction {
            val (archived, active) =
                goals
                    .allLive()
                    .sortedWith(GOAL_ORDER)
                    .map { goal ->
                        GoalSummary(goal, GoalProgress.of(goal, transactions.linkedToGoal(goal.meta.id), today))
                    }.partition { it.goal.meta.isArchived }
            GoalLists(active = active, archived = archived)
        }

    /**
     * The detail of goal [id], active or archived, or null if the goal is unknown or deleted.
     *
     * @param id the goal.
     * @param today the day progress is worked out for.
     * @throws ArithmeticException if the goal's sum does not fit in a `Long`.
     */
    suspend fun detail(
        id: GoalId,
        today: LocalDate,
    ): GoalDetail? =
        runner.inTransaction {
            goals.getLive(id)?.let { goal ->
                val linked = transactions.linkedToGoal(id).sortedWith(NEWEST_FIRST)
                GoalDetail(
                    goal = goal,
                    progress = GoalProgress.of(goal, linked, today),
                    contributions = linked.take(GoalLimits.DETAIL_ROWS),
                    contributionCount = linked.size,
                )
            }
        }

    private companion object {
        val GOAL_ORDER: Comparator<Goal> =
            compareBy<Goal>({ Validation.nameKey(it.name) }, { it.meta.id.value })

        /** Newest contribution first; the same moment by transaction id ascending, as the loan detail does. */
        val NEWEST_FIRST: Comparator<LedgerTransaction> =
            compareByDescending<LedgerTransaction> { it.occurredAt }.thenBy { it.meta.id.value }
    }
}
