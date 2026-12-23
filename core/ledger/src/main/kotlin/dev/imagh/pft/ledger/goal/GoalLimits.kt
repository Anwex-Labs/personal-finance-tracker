package dev.imagh.pft.ledger.goal

/**
 * The static limits of goals (CLAUDE.md §3.5: static values live in typed code, not the DB). What a user sets
 * on one goal (its target and date) is database data, audited.
 */
object GoalLimits {
    /** Most contributions a goal's detail lists, newest first; its progress counts them all. */
    const val DETAIL_ROWS = 24
}
