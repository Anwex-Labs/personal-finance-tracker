package dev.imagh.pft.ledger.goal

import dev.imagh.pft.ledger.entity.EntityMeta
import dev.imagh.pft.ledger.entity.LedgerEntity
import dev.imagh.pft.ledger.ids.GoalId
import dev.imagh.pft.ledger.validation.LedgerLimits
import dev.imagh.pft.money.Paise
import java.time.LocalDate

/**
 * An amount the household is saving towards (slice G): an emergency fund, a holiday, a new phone. The goal holds
 * only what the user typed; what has been **saved** is never stored (INT-6): contributions are ordinary
 * transactions linked to the goal, and [GoalProgress] adds them up when asked.
 *
 * Built only by [GoalService], which validates and trims what the user typed; a stored row is rebuilt through
 * this constructor, so the amounts are checked here too and **construction fails closed** with
 * `IllegalArgumentException` (a fixed message that names no value) when they are out of range.
 *
 * A goal is **archived** (`meta.archivedAt`), never given a status of its own: an archived goal keeps its name
 * and its contributions keep counting. It is deleted as a tombstone and can be restored (INT-3).
 *
 * @param name what the user calls it, trimmed. Unique among goals that are not deleted (see [GoalService]).
 *   Never logged (CLAUDE.md §3.7).
 * @param targetAmount what is to be saved, in paise: positive, at most [LedgerLimits.MAX_AMOUNT].
 * @param targetDate the day to have saved it by (years 1 to 9999), or null. It may be in the past.
 * @param savedBeforeTracking paise set aside before tracking began, from 0 to [LedgerLimits.MAX_AMOUNT]; it may
 *   exceed the target. Editable: nothing is scheduled from it.
 */
data class Goal(
    override val meta: EntityMeta<GoalId>,
    val name: String,
    val targetAmount: Paise,
    val targetDate: LocalDate?,
    val savedBeforeTracking: Paise,
) : LedgerEntity<GoalId, Goal> {
    init {
        require(targetAmount.value in 1..LedgerLimits.MAX_AMOUNT.value) { "The target is out of range" }
        require(savedBeforeTracking.value in 0..LedgerLimits.MAX_AMOUNT.value) {
            "The amount saved before tracking is out of range"
        }
    }

    override val auditType = "goal"

    /** Every column under its name: the date as ISO text (null when there is none), amounts in paise as text. */
    override fun auditFields(): Map<String, String?> =
        mapOf(
            "name" to name,
            "target_amount" to targetAmount.value.toString(),
            "target_date" to targetDate?.toString(),
            "saved_before_tracking" to savedBeforeTracking.value.toString(),
        )

    override fun withMeta(meta: EntityMeta<GoalId>) = copy(meta = meta)
}
