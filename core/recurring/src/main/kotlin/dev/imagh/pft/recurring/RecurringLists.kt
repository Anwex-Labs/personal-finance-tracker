package dev.imagh.pft.recurring

/**
 * What the Recurring screen lists (plan ED13). Deleted rules are on none of them.
 *
 * @param needsYou the waiting dates of live rules of any status, oldest first, then by name (without case),
 *   then by rule id.
 * @param active ACTIVE rules by next due date (a rule with none last), then name, then id.
 * @param inactive PAUSED and CANCELLED rules by name, then id.
 */
data class RecurringLists(
    val needsYou: List<DueItem>,
    val active: List<RuleSummary>,
    val inactive: List<RuleSummary>,
)
