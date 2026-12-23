package dev.imagh.pft.ledger.goal

import dev.imagh.pft.money.Paise
import java.time.LocalDate

/**
 * The new values of a goal's editable parts, **untrusted until [GoalService.edit] has validated them**. Every
 * part of a goal is editable, and each is given: there are no defaults, so an edit cannot clear a date or an
 * amount by leaving it out.
 *
 * @param name the goal's name; trimmed, length-checked and unique.
 * @param targetAmount what is to be saved, in paise, positive.
 * @param targetDate the day to have saved it by, or null to have none.
 * @param savedBeforeTracking paise set aside before tracking began, zero or more.
 */
data class GoalEdit(
    val name: String,
    val targetAmount: Paise,
    val targetDate: LocalDate?,
    val savedBeforeTracking: Paise,
)

/**
 * This edit with the name trimmed and everything checked by the same rules as [GoalDraft.validated]. Pure.
 *
 * @throws dev.imagh.pft.ledger.validation.LedgerError for the refusals listed on [GoalDraft.validated].
 */
internal fun GoalEdit.validated(): GoalEdit =
    copy(name = GoalDraft(name, targetAmount, targetDate, savedBeforeTracking).validated().name)

/** This goal with [edit] applied; [edit] must already be validated. Nothing outside the edit changes. */
internal fun Goal.applying(edit: GoalEdit): Goal =
    copy(
        name = edit.name,
        targetAmount = edit.targetAmount,
        targetDate = edit.targetDate,
        savedBeforeTracking = edit.savedBeforeTracking,
    )
