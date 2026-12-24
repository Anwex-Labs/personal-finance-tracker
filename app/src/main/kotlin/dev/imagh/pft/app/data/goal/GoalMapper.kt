package dev.imagh.pft.app.data.goal

import dev.imagh.pft.app.data.common.EntityMapper
import dev.imagh.pft.app.data.common.MetaMapper
import dev.imagh.pft.ledger.goal.Goal
import dev.imagh.pft.ledger.ids.GoalId
import dev.imagh.pft.ledger.validation.LedgerLimits
import dev.imagh.pft.money.Paise
import java.time.LocalDate
import java.time.format.DateTimeParseException

/**
 * Maps a core [Goal] to its [GoalEntity] row and back.
 *
 * A stored goal is untrusted on read (a corrupt row, or data synced from a newer version in M2), so an
 * inconsistent one **fails closed** with `IllegalStateException`, never a fallback (slice G plan §4). Each
 * message names the **column** and never the stored value (CLAUDE.md §3.7). The amount checks run before [Goal]
 * is built: its own `init` would refuse the same amounts, but with a different exception type and no column named.
 *
 * What the mapper checks: a `target_amount` that is not positive or is over the largest amount, a
 * `saved_before_tracking` below zero or over the largest amount, and an unparsable `target_date`.
 */
object GoalMapper : EntityMapper<Goal, GoalEntity> {
    override fun toRow(model: Goal): GoalEntity =
        GoalEntity(
            meta = MetaMapper.toColumns(model.meta),
            name = model.name,
            targetAmount = model.targetAmount.value,
            targetDate = model.targetDate?.toString(),
            savedBeforeTracking = model.savedBeforeTracking.value,
        )

    /**
     * The goal stored in [row].
     *
     * @throws IllegalStateException if an amount is out of its range or the date is unparsable (the message names
     *   the column, never the value).
     */
    override fun toModel(row: GoalEntity): Goal {
        check(row.targetAmount in 1..LedgerLimits.MAX_AMOUNT.value) { outOfRange("target_amount") }
        check(row.savedBeforeTracking in 0..LedgerLimits.MAX_AMOUNT.value) { outOfRange("saved_before_tracking") }
        return Goal(
            meta = MetaMapper.toMeta(row.meta, ::GoalId),
            name = row.name,
            targetAmount = Paise(row.targetAmount),
            targetDate = row.targetDate?.let(::parseTargetDate),
            savedBeforeTracking = Paise(row.savedBeforeTracking),
        )
    }

    private fun outOfRange(column: String) = "A goal row has a value out of range in column $column"

    private fun parseTargetDate(stored: String): LocalDate =
        try {
            LocalDate.parse(stored)
        } catch (_: DateTimeParseException) {
            error("A goal row has an unparsable date in column target_date")
        }
}
