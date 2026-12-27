package dev.imagh.pft.app.ui.transactions

import dev.imagh.pft.ledger.goal.GoalLinks
import dev.imagh.pft.ledger.goal.GoalOverview
import dev.imagh.pft.ledger.goal.GoalService
import dev.imagh.pft.ledger.ids.GoalId
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.money.Paise
import java.time.LocalDate

/**
 * The "Goal" fact of a transaction's detail (slice G6b, plan GD12): the goal it counts towards.
 *
 * @property goalId the goal's id, carried so a tap can open it.
 * @property name the goal's name (an archived goal is still named), or null when the goal is deleted (or was never
 *   stored): the fact then reads "deleted goal" and is not tappable.
 */
internal data class GoalFact(
    val goalId: String,
    val name: String?,
) {
    /** A tap opens the goal's detail, unless the goal is gone. */
    val tappable: Boolean get() = name != null
}

/**
 * One goal the picker offers.
 *
 * @property id the goal's id.
 * @property name the goal's name.
 * @property saved what counts towards it now.
 * @property target what it saves for.
 * @property reached true when core says the target is met.
 */
internal data class GoalChoice(
    val id: String,
    val name: String,
    val saved: Paise,
    val target: Paise,
    val reached: Boolean,
)

/**
 * The detail screen's way to goals (slice G6b): what the "Goal" fact names, which active goals the picker offers,
 * the two link writes, all through `GoalLinks`, the only writer of a transaction's goal link, and the restore that
 * is the Undo of a goal deleted from a detail opened from here. [DetailStore] reaches it through [DetailLinks]. It
 * adds no rule of its own (core validates each write), and nothing here logs.
 *
 * @param links links a transaction to a goal and unlinks it.
 * @param goals reads a live goal, to name the one a transaction points at, and restores a deleted one.
 * @param overview lists the goals, for the picker.
 */
internal class DetailGoals(
    private val links: GoalLinks,
    private val goals: GoalService,
    private val overview: GoalOverview,
) {
    /** The goal fact for [id], or null when the transaction counts towards none. */
    suspend fun factOf(id: GoalId?): GoalFact? = id?.let { GoalFact(it.value, goals.get(it)?.name) }

    /** The active goals, by name ignoring case then by id (core's order): what Add to goal offers. */
    suspend fun choices(today: LocalDate): List<GoalChoice> =
        overview.lists(today).active.map { (goal, progress) ->
            GoalChoice(goal.meta.id.value, goal.name, progress.saved, goal.targetAmount, progress.reached)
        }

    /** Makes [transaction] a contribution to [goal] (a transfer: on its incoming leg). */
    suspend fun link(
        transaction: TransactionId,
        goal: GoalId,
    ) {
        links.link(transaction, goal)
    }

    /** Stops [transaction] counting towards its goal. */
    suspend fun unlink(transaction: TransactionId) {
        links.unlink(transaction)
    }

    /** Brings the deleted goal [id] back; its contributions kept their link. */
    suspend fun restore(id: GoalId) {
        goals.restore(id)
    }
}
