package dev.imagh.pft.ledger.goal

import dev.imagh.pft.ledger.time.AnchoredDates
import dev.imagh.pft.ledger.transaction.LedgerTransaction
import dev.imagh.pft.ledger.transaction.TxnState
import dev.imagh.pft.money.Paise
import java.time.LocalDate

/**
 * How far a goal has got (plan GD6): a pure reading of the goal and the transactions that contribute to it.
 * Nothing is stored (INT-6), so a deleted contribution drops out and a restored one returns with no
 * bookkeeping.
 *
 * Every contribution **adds** its whole amount, whatever its type (an itemised one counts once). There is no
 * exclusion here for a purchase converted to EMI, which has left every ledger sum: such a transaction can
 * never be linked to a goal (plan GD5), so the caller cannot pass one.
 *
 * @param savedVerified the amount saved before tracking plus the verified contributions.
 * @param savedUnverified the contributions still waiting to be confirmed.
 * @param saved [savedVerified] plus [savedUnverified]; it may pass the target.
 * @param left what is still to be saved; never below 0.
 * @param reached whether [saved] is the target or more, unverified contributions included.
 * @param verifiedBps [savedVerified] as basis points of the target, rounded down, at most 10,000.
 * @param unverifiedBps what the unverified contributions add to that: with [verifiedBps] it is exactly the
 *   share of [saved] (rounded down, at most 10,000), so the two parts of a progress bar never pass the whole.
 * @param monthsLeft the calendar months left to the target date, this one included (at least 1); null with no
 *   target date, one before today, or a goal reached.
 * @param perMonth [left] spread over [monthsLeft], rounded up to a whole paisa; null when [monthsLeft] is.
 * @param targetPassed whether the target date is before today and the goal is not reached.
 */
data class GoalProgress(
    val savedVerified: Paise,
    val savedUnverified: Paise,
    val saved: Paise,
    val left: Paise,
    val reached: Boolean,
    val verifiedBps: Int,
    val unverifiedBps: Int,
    val monthsLeft: Int?,
    val perMonth: Paise?,
    val targetPassed: Boolean,
) {
    /** The progress of one goal. */
    companion object {
        private const val FULL_BPS = 10_000

        /**
         * The progress of [goal] on [today] given [contributions], its live linked transactions. The caller
         * supplies the right ones; they are counted as they are.
         *
         * @throws ArithmeticException if a sum does not fit in a `Long`; never wraps.
         */
        fun of(
            goal: Goal,
            contributions: List<LedgerTransaction>,
            today: LocalDate,
        ): GoalProgress {
            val savedVerified = goal.savedBeforeTracking + contributions.total(TxnState.VERIFIED)
            val savedUnverified = contributions.total(TxnState.UNVERIFIED)
            val saved = savedVerified + savedUnverified
            val target = goal.targetAmount
            val reached = saved >= target
            val left = maxOf(Paise.ZERO, target - saved)
            val verifiedBps = shareBps(savedVerified, target)
            val targetDate = goal.targetDate?.takeUnless { reached }
            val monthsLeft =
                targetDate
                    ?.takeUnless { it.isBefore(today) }
                    ?.let { AnchoredDates.monthsBetween(today, it).toInt() + 1 }
            return GoalProgress(
                savedVerified = savedVerified,
                savedUnverified = savedUnverified,
                saved = saved,
                left = left,
                reached = reached,
                verifiedBps = verifiedBps,
                unverifiedBps = shareBps(saved, target) - verifiedBps,
                monthsLeft = monthsLeft,
                perMonth = monthsLeft?.let { Paise(-Math.floorDiv(-left.value, it.toLong())) },
                targetPassed = targetDate?.isBefore(today) == true,
            )
        }

        private fun List<LedgerTransaction>.total(state: TxnState): Paise =
            filter { it.state == state }.fold(Paise.ZERO) { sum, transaction -> sum + transaction.amount }

        /**
         * [part] of [target] in basis points, rounded down and capped. A part at or above the target is capped
         * before multiplying; below it, the product fits, as a target is at most `MAX_AMOUNT`.
         */
        private fun shareBps(
            part: Paise,
            target: Paise,
        ): Int = if (part >= target) FULL_BPS else (part.value * FULL_BPS / target.value).toInt()
    }
}
