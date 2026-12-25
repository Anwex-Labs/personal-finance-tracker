package dev.imagh.pft.ledger.goal

import dev.imagh.pft.ledger.transaction.LedgerTransaction

/**
 * Everything a goal's detail shows (plan GD7), read at one moment.
 *
 * @param goal the goal, active or archived.
 * @param progress its [GoalProgress], counted from **all** its live contributions, not only the ones in
 *   [contributions].
 * @param contributions the newest [GoalLimits.DETAIL_ROWS] live contributions, newest first; ones made at the
 *   same moment are ordered by transaction id, ascending. A transfer is one row, its incoming leg.
 * @param contributionCount how many live contributions the goal has in all, so the screen can say "and n
 *   earlier".
 */
data class GoalDetail(
    val goal: Goal,
    val progress: GoalProgress,
    val contributions: List<LedgerTransaction>,
    val contributionCount: Int,
)
