package dev.imagh.pft.app.ui.recurring

import dev.imagh.pft.app.ui.common.FieldError
import dev.imagh.pft.app.ui.common.checkAmount
import dev.imagh.pft.app.ui.common.positive
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.validation.LedgerLimits
import dev.imagh.pft.ledger.validation.Validation
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.RecurringRuleDraft
import dev.imagh.pft.recurring.RecurringRuleEdit
import dev.imagh.pft.recurring.RuleKind
import dev.imagh.pft.recurring.schedule.RecurrenceSchedule

/**
 * What a valid form holds, ready to become a draft or an edit.
 *
 * @property edit the fields every rule can change, with the trimmed name; what an edit sends (plan §12 Q1).
 * @property kind the rule's kind (a new rule's choice; an edited rule's own).
 * @property type the rule's type (likewise).
 * @property schedule when it falls due; its first date and "Every" are a new rule's choice (an edited rule's own,
 *   never sent) and its end is [edit]'s.
 */
internal class RecurringValues(
    val edit: RecurringRuleEdit,
    val kind: RuleKind,
    val type: TransactionType,
    val schedule: RecurrenceSchedule,
) {
    /** The draft of a new rule; core validates it again. */
    fun toDraft(): RecurringRuleDraft =
        RecurringRuleDraft(
            name = edit.name,
            kind = kind,
            type = type,
            amount = edit.amount,
            accountId = edit.accountId,
            toAccountId = edit.toAccountId,
            categoryId = edit.categoryId,
            tagIds = edit.tagIds,
            schedule = schedule,
            mode = edit.mode,
        )
}

/**
 * The outcome of [validated].
 *
 * @property state the form to show: every field checked, with its error where it has one.
 * @property values the values when every field is valid, else null.
 */
internal class RecurringEditVerdict(
    val state: RecurringEditUiState,
    val values: RecurringValues?,
)

/**
 * Checks every field at once, so every error shows together: the name through core's `Validation.requireName`, the
 * amount through `PaiseParser` and positivity, "Every" and the count as ASCII whole numbers, the end date against
 * the first date, and the accounts as required. Core checks each again on save, and alone judges what needs the
 * database or today (the accounts' state, "To account" being a different one, how old the first date is).
 */
internal fun RecurringEditUiState.validated(): RecurringEditVerdict {
    val nameCheck = name.check { Validation.requireName(it, LedgerLimits.MAX_NAME_LENGTH) }
    val amountCheck = amount.checkAmount().positive()
    val everyCheck = every.checkWholeNumber(EVERY_RANGE)
    val countCheck = if (ends == RecurringEnds.AFTER_COUNT) count.checkWholeNumber(COUNT_RANGE) else null
    val dateError = endDateError()
    val accountError = if (accountId == null) FieldError.Required else null
    val toAccountError = if (isTransfer && toAccountId == null) FieldError.Required else null
    val checked =
        copy(
            name = nameCheck.state,
            amount = amountCheck.state,
            every = everyCheck.state,
            count = countCheck?.state ?: count,
            accountError = accountError,
            toAccountError = toAccountError,
            endsError = dateError,
        )
    val maxCount = countCheck?.value
    val blocked = accountError != null || toAccountError != null || dateError != null
    val values =
        if (blocked || (countCheck != null && maxCount == null)) {
            null
        } else {
            assemble(nameCheck.value, amountCheck.value, everyCheck.value, maxCount)
        }
    return RecurringEditVerdict(checked, values)
}

/** Why "Ends on" is refused: no date, or one before the first date. Null when the end is not a date or is fine. */
private fun RecurringEditUiState.endDateError(): FieldError? {
    val end = endsOn
    val start = startsOn
    return when {
        ends != RecurringEnds.ON_DATE -> null
        end == null -> FieldError.Required
        start != null && end < start -> FieldError.EndsBeforeStart
        else -> null
    }
}

/** The values of a valid form, or null if the name, the amount or "Every" has none, or the form is not loaded. */
private fun RecurringEditUiState.assemble(
    name: String?,
    amount: Paise?,
    every: Int?,
    maxCount: Int?,
): RecurringValues? {
    val account = accountId
    val start = startsOn
    val typed = name != null && amount != null && every != null
    return if (typed && account != null && start != null) {
        val endDate = endsOn.takeIf { ends == RecurringEnds.ON_DATE }
        val edit =
            RecurringRuleEdit(
                name = name,
                amount = amount,
                accountId = account,
                toAccountId = toAccountId.takeIf { isTransfer },
                categoryId = categoryId.takeIf { !isTransfer },
                tagIds = tagIds,
                endDate = endDate,
                maxCount = maxCount,
                mode = mode,
            )
        RecurringValues(edit, kind, type, RecurrenceSchedule(frequency, every, start, endDate, maxCount))
    } else {
        null
    }
}
