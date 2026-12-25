package dev.imagh.pft.ledger.goal

/**
 * One goal on the Goals list: the [goal] and how far it has got.
 *
 * @param goal the goal, active or archived.
 * @param progress its [GoalProgress], counted from its live linked transactions at the moment of the read.
 */
data class GoalSummary(
    val goal: Goal,
    val progress: GoalProgress,
)
