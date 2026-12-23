package dev.imagh.pft.ledger.goal

import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.ledger.validation.LedgerLimits
import dev.imagh.pft.ledger.validation.Validation
import dev.imagh.pft.money.Paise
import java.time.LocalDate

/**
 * What the user entered for a new goal, **untrusted until [GoalService.create] has validated it**.
 *
 * @param name required; trimmed, length-checked, and unique among goals that are not deleted.
 * @param targetAmount what is to be saved, in paise, positive.
 * @param targetDate the day to have saved it by (years 1 to 9999), or null. A past date is allowed.
 * @param savedBeforeTracking paise already set aside before tracking began; zero if none. It may exceed
 *   [targetAmount].
 */
data class GoalDraft(
    val name: String,
    val targetAmount: Paise,
    val targetDate: LocalDate? = null,
    val savedBeforeTracking: Paise = Paise.ZERO,
)

/**
 * This draft with the name trimmed and every part checked against its range: what [GoalService] writes. Pure.
 * Whether the name is free needs the stored goals, so the service checks that.
 *
 * @throws LedgerError.BlankName / [LedgerError.NameTooLong] for the name.
 * @throws LedgerError.AmountNotPositive / [LedgerError.AmountTooLarge] for the target.
 * @throws LedgerError.InvalidRange for a target date outside years 1 to 9999, or a negative amount saved
 *   before tracking.
 * @throws LedgerError.AmountTooLarge for an amount saved before tracking above [LedgerLimits.MAX_AMOUNT].
 */
internal fun GoalDraft.validated(): GoalDraft {
    val checkedName = Validation.requireName(name, LedgerLimits.MAX_NAME_LENGTH)
    Validation.requireAmount(targetAmount)
    if (targetDate != null && targetDate.year !in MIN_YEAR..MAX_YEAR) throw LedgerError.InvalidRange()
    if (savedBeforeTracking.value < 0) throw LedgerError.InvalidRange()
    Validation.requireBalance(savedBeforeTracking)
    return copy(name = checkedName)
}

private const val MIN_YEAR = 1
private const val MAX_YEAR = 9999
