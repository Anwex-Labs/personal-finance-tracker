package dev.imagh.pft.ledger.goal

/**
 * The goals a list screen shows, split in two: [active] and [archived]. A deleted goal is in neither. Each list
 * is sorted by name ignoring case, then by id, so equal names never reorder between reads.
 */
data class GoalLists(
    val active: List<GoalSummary>,
    val archived: List<GoalSummary>,
)
