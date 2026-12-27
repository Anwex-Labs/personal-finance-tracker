package dev.imagh.pft.app.ui.goals

import dev.imagh.pft.app.ui.common.FieldCheck
import dev.imagh.pft.app.ui.common.FieldState
import dev.imagh.pft.app.ui.common.checkAmount
import dev.imagh.pft.app.ui.common.positive
import dev.imagh.pft.ledger.goal.Goal
import dev.imagh.pft.ledger.goal.GoalDraft
import dev.imagh.pft.ledger.validation.LedgerLimits
import dev.imagh.pft.ledger.validation.Validation
import dev.imagh.pft.money.Paise
import dev.imagh.pft.money.PaiseFormat

/** The rupee sign [PaiseFormat] puts first; the form shows it as a prefix, not as text. */
private const val RUPEE_SIGN = "₹"

/** This state after [change]: the edited field loses its error, and every change clears the save-failed message. */
internal fun GoalEditUiState.after(change: GoalEditChange): GoalEditUiState {
    val next =
        when (change) {
            is GoalEditChange.Name -> copy(name = name.edit(change.text))
            is GoalEditChange.Target -> copy(target = target.edit(change.text))
            is GoalEditChange.TargetDate -> copy(targetDate = change.date)
            is GoalEditChange.SavedBefore -> copy(savedBefore = savedBefore.edit(change.text))
        }
    return next.copy(saveFailed = false)
}

/**
 * This form filled in from [goal]: every field it shows. Amounts keep their paise, so saving the form as it opened
 * changes nothing; nothing saved before tracking is a blank field (blank means zero) and no date stays none.
 */
internal fun GoalEditUiState.prefilled(goal: Goal): GoalEditUiState =
    copy(
        name = FieldState(goal.name),
        target = FieldState(amountText(goal.targetAmount)),
        targetDate = goal.targetDate,
        savedBefore =
            FieldState(
                goal.savedBeforeTracking
                    .takeIf { it != Paise.ZERO }
                    ?.let(::amountText)
                    .orEmpty(),
            ),
    )

/** [amount] as the form's fields hold it: grouped, with paise, without the rupee sign. */
private fun amountText(amount: Paise): String = PaiseFormat.format(amount).removePrefix(RUPEE_SIGN)

/**
 * The outcome of [validated].
 *
 * @property state the form to show: every field checked, with its error where it has one.
 * @property values what to save when every field is valid (the name trimmed), else null.
 */
internal class GoalEditVerdict(
    val state: GoalEditUiState,
    val values: GoalDraft?,
)

/**
 * Checks every field at once, so every error shows together: the name through core's `Validation.requireName`, the
 * target through `PaiseParser` and positivity, and the amount saved before tracking through `PaiseParser` when
 * anything is typed (blank is zero; unreadable text is an error, never zero). `GoalService` checks all of it again
 * on save, the target date included (the date picker cannot produce one that core refuses).
 */
internal fun GoalEditUiState.validated(): GoalEditVerdict {
    val nameCheck = name.check { Validation.requireName(it, LedgerLimits.MAX_NAME_LENGTH) }
    val targetCheck = target.checkAmount().positive()
    val savedCheck = savedBefore.checkOptionalAmount()
    val checked = copy(name = nameCheck.state, target = targetCheck.state, savedBefore = savedCheck.state)
    val checkedName = nameCheck.value
    val amount = targetCheck.value
    val before = savedCheck.value
    val values =
        if (checkedName != null && amount != null && before != null) {
            GoalDraft(checkedName, amount, targetDate, before)
        } else {
            null
        }
    return GoalEditVerdict(checked, values)
}

/** An amount that may be left out: blank is zero, anything else is read by [checkAmount]. */
private fun FieldState.checkOptionalAmount(): FieldCheck<Paise> =
    if (text.isBlank()) FieldCheck(Paise.ZERO, copy(error = null)) else checkAmount()
