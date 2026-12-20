package dev.imagh.pft.app.ui.recurring

import dev.imagh.pft.app.ui.common.FieldState
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.recurring.ProblemState
import dev.imagh.pft.recurring.TemplateRecord
import java.time.LocalDate

/**
 * Why a date cannot be added as it stands (plan ED11): one reference of its rule that is archived, deleted or
 * gone. Plain enums, never a name: the sheet words it from fixed strings ([RecurringRowMapper.blockedMessage]).
 *
 * @property record which reference of the rule it is.
 * @property state what is wrong with it.
 */
internal data class BlockedReason(
    val record: TemplateRecord,
    val state: ProblemState,
)

/**
 * What the confirm sheet (plan ED15) shows for one waiting or upcoming date: the rule's name and due date, the
 * amount and the day the user may change before confirming (a variable bill), and, for a date that cannot be
 * added, the reasons and no Confirm. Held by [RecurringViewModel] so it survives rotation; Skip needs nothing
 * from it but the rule and the due date. The day is chosen with the date picker, which offers only years 1900 to
 * 2100, so it has no error of its own.
 *
 * @property ruleId the rule the date belongs to.
 * @property dueDate the date it fell due; it identifies the occurrence and is never changed by the sheet.
 * @property name the rule's name, shown only (never logged).
 * @property type the rule's type, for the amount's meaning.
 * @property amount what the user typed, prefilled with the rule's amount; an amount error shows under it.
 * @property occurredOn the day the transaction will be dated, prefilled with [dueDate].
 * @property reasons the references of the rule that can no longer be used; when there are any the sheet shows
 *   "Couldn't add automatically: ..." and **Edit rule** in place of Confirm (Skip stays).
 * @property working a confirm or skip is in flight: the sheet disables both buttons.
 * @property loanId the loan of an EMI rule (null for any other rule): "Edit rule" opens the loan form for it, because
 *   an EMI rule is edited only through its loan (slice F, plan FD9).
 */
internal data class ConfirmSheetState(
    val ruleId: RecurringRuleId,
    val dueDate: LocalDate,
    val name: String,
    val type: TransactionType,
    val amount: FieldState,
    val occurredOn: LocalDate,
    val reasons: Set<BlockedReason> = emptySet(),
    val working: Boolean = false,
    val loanId: LoanId? = null,
) {
    /** What "Edit rule" opens: this rule, and its loan when it is an EMI rule. */
    val editTarget: RuleEditTarget get() = RuleEditTarget(ruleId, loanId)

    /** Whether the sheet offers Confirm: false while the rule's references are unusable. */
    val canConfirm: Boolean get() = reasons.isEmpty()
}

/** One edit of the sheet's fields: the screen sends these through [RecurringViewModel.onSheetChange]. */
internal sealed interface SheetChange {
    /** The amount field's full new text, exactly as typed. */
    data class Amount(
        val text: String,
    ) : SheetChange

    /** The day the user picked for the transaction. */
    data class Day(
        val date: LocalDate,
    ) : SheetChange
}

/** This sheet after [change]: an amount edit clears the amount's error (the typed text is never altered). */
internal fun ConfirmSheetState.with(change: SheetChange): ConfirmSheetState =
    when (change) {
        is SheetChange.Amount -> copy(amount = amount.edit(change.text))
        is SheetChange.Day -> copy(occurredOn = change.date)
    }

/**
 * A rule a screen is asked to open for editing, with its loan when it is an EMI rule: the navigation host chooses the
 * loan form or the rule form from it (one place, `ruleEditorRoute`), so no caller repeats the choice.
 *
 * @property ruleId the rule.
 * @property loanId its loan, or null for a rule that is edited as itself.
 */
internal data class RuleEditTarget(
    val ruleId: RecurringRuleId,
    val loanId: LoanId?,
)
