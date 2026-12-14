package dev.imagh.pft.recurring

/**
 * What one [RecurringCatchUp.catchUp] run did, as counts only (no amounts, names, ids or messages: it may be
 * logged and shown, CLAUDE.md §3.7).
 *
 * @property created due dates of AUTO rules that became unverified transactions.
 * @property pending due dates of CONFIRM rules now waiting for the user.
 * @property blocked due dates of AUTO rules that could not be created (an account, category or tag the rule
 *   uses was deleted or archived) and now wait for the user as PENDING; they are **not** counted in [pending].
 * @property failedRules rules the run gave up on after an unexpected error. Dates before the failing one
 *   stay written; the failed date has nothing written and the next run retries it.
 */
data class CatchUpResult(
    val created: Int,
    val pending: Int,
    val blocked: Int,
    val failedRules: Int,
)
