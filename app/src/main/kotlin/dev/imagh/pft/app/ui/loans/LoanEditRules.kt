package dev.imagh.pft.app.ui.loans

import dev.imagh.pft.app.ui.common.FieldError
import dev.imagh.pft.app.ui.common.checkAmount
import dev.imagh.pft.app.ui.common.formMessageRes
import dev.imagh.pft.app.ui.common.positive
import dev.imagh.pft.ledger.validation.LedgerError
import java.time.LocalDate

/** The kind of record a refusal names (core's recurring template check uses the same word; it is never a name). */
private const val ACCOUNT = "account"

/**
 * This state after [change] (slice F6b, plan FD13). Every change clears the save-failed message. A change to a field
 * that is fixed once a loan exists (the first EMI date, EMIs already paid and the tracking switch) does nothing
 * while [LoanEditUiState.editing] (plan §12 Q4), the account and mode changes do nothing where the form shows no
 * schedule, and **every field of the loan is fixed in [LoanEditUiState.scheduleMode]**, where only the account and
 * the mode change.
 */
internal fun LoanEditUiState.after(change: LoanEditChange): LoanEditUiState {
    val next =
        when (change) {
            is LoanEditChange.FirstEmi,
            is LoanEditChange.EmisPaid,
            is LoanEditChange.Track,
            -> if (editing) this else afterFixedField(change)
            is LoanEditChange.PaysFrom,
            is LoanEditChange.Mode,
            -> if (scheduleShown) afterScheduleField(change) else this
            else -> if (scheduleMode) this else afterLoanField(change)
        }
    return next.copy(saveFailed = false)
}

/** [change] to a field that is fixed once a loan exists; only reached when creating. */
private fun LoanEditUiState.afterFixedField(change: LoanEditChange): LoanEditUiState =
    when (change) {
        // A new date moves the schedule's start, so "Set how many EMIs were already paid" may no longer hold.
        is LoanEditChange.FirstEmi ->
            copy(
                firstEmiOn = change.date,
                emisPaid = if (emisPaid.error == FieldError.SetEmisPaid) emisPaid.copy(error = null) else emisPaid,
            )
        is LoanEditChange.EmisPaid -> copy(emisPaid = emisPaid.edit(change.text))
        is LoanEditChange.Track -> copy(tracking = change.on, accountError = null)
        else -> this
    }

/** [change] to the schedule's account or mode. */
private fun LoanEditUiState.afterScheduleField(change: LoanEditChange): LoanEditUiState =
    when (change) {
        is LoanEditChange.PaysFrom -> copy(accountId = change.id, accountError = null)
        is LoanEditChange.Mode -> copy(mode = change.mode)
        else -> this
    }

/** [change] to a field that is editable on every loan. */
private fun LoanEditUiState.afterLoanField(change: LoanEditChange): LoanEditUiState =
    when (change) {
        is LoanEditChange.Lender -> copy(lender = lender.edit(change.text))
        is LoanEditChange.Name -> copy(name = name.edit(change.text))
        is LoanEditChange.EmiAmount -> copy(emiAmount = emiAmount.edit(change.text))
        is LoanEditChange.Tenure -> copy(tenure = tenure.edit(change.text))
        is LoanEditChange.Principal -> copy(principal = principal.edit(change.text))
        is LoanEditChange.Rate -> copy(rate = rate.edit(change.text))
        is LoanEditChange.Fragment -> copy(fragment = fragment.edit(change.text))
        else -> this
    }

/**
 * This state after core refused the save with [rule], when the refusal is about one field, or null when it is not one
 * the form shows itself (the caller then treats it as a vanished loan or an unexpected failure). The form checks every
 * field itself first, so most of these are guards that cannot fire in practice; each still lands on its own field
 * rather than a generic failure.
 *
 * - A blank lender, a lender or name that is too long, a fragment that is not four digits and an amount that is not
 *   positive or is too large are on their fields (core does not say which of the lender and the name, or of the EMI
 *   and the principal; the text typed tells).
 * - An account that is archived, deleted or gone since the form opened is on Pays from.
 * - **[LedgerError.InvalidRange] has three meanings in core** (`LoanScheduleService`): the first unpaid EMI is more
 *   than `RecurringLimits.MAX_PAST_START_DAYS` days back, the loan already has a live EMI rule, or the loan is
 *   closed (and, for a late schedule, every EMI is paid). Only the first is told apart, by the one fact behind it:
 *   **a schedule that would start more than that far back** ([today] is core's own "today"). On a new loan it is
 *   the user's to fix, by setting how many EMIs were already paid. **In [LoanEditUiState.scheduleMode] the paid
 *   count is fixed**, so it is not shown on that field: the form already says it itself
 *   ([LoanEditUiState.scheduleTooOld]) and the refusal only ends the save. The other meanings are not this form's to
 *   word: an edit never adds a schedule, so they are not shown (null), and an invalid range with nothing to say about
 *   the start is the same.
 * - A purchase being converted that was linked to a loan, turned into an income, or added to a goal, since the form
 *   opened (`LoanLinked`, `NotLinkable`, `GoalLinked`) is [LoanEditUiState.purchaseRefusal], a fixed message: the
 *   save was rolled back.
 * - Everything else (a loan or purchase that vanished, a rule this form cannot reach such as `ManagedByLoan`) is null.
 *
 * The state is no longer saving. Nothing is logged: these are answers, not failures.
 */
internal fun LoanEditUiState.refusedBy(
    rule: LedgerError,
    today: LocalDate,
): LoanEditUiState? =
    when (rule) {
        is LedgerError.BlankName -> copy(lender = lender.copy(error = FieldError.Required))
        is LedgerError.NameTooLong -> nameTooLong(rule.max)
        is LedgerError.InvalidMaskedIdentifier -> copy(fragment = fragment.copy(error = FieldError.InvalidLastFour))
        is LedgerError.AmountNotPositive, is LedgerError.AmountTooLarge -> amountRefused()
        is LedgerError.InvalidRange -> invalidRange(today)
        is LedgerError.NotFound -> unavailable(rule.what)
        is LedgerError.Deleted -> unavailable(rule.what)
        is LedgerError.Archived -> unavailable(rule.what)
        is LedgerError.LoanLinked, is LedgerError.NotLinkable, is LedgerError.GoalLinked -> purchaseRefused(rule)
        else -> null
    }?.copy(saving = false)

/** This state with the fixed message for [rule] (a link answer) as the purchase refusal. */
private fun LoanEditUiState.purchaseRefused(rule: LedgerError): LoanEditUiState? =
    rule.formMessageRes()?.let { copy(purchaseRefusal = it) }

/** The meaning of an invalid range this form can word (see [refusedBy]), or null. */
private fun LoanEditUiState.invalidRange(today: LocalDate): LoanEditUiState? =
    when {
        !startsTooLongAgo(today) -> null
        scheduleMode -> this
        else -> copy(emisPaid = emisPaid.copy(error = FieldError.SetEmisPaid))
    }

/** The lender if its trimmed text is over [max], else the name (the only other field core measures that way). */
private fun LoanEditUiState.nameTooLong(max: Int): LoanEditUiState =
    if (lender.text.trim().length > max) {
        copy(lender = lender.copy(error = FieldError.TooLong(max)))
    } else {
        copy(name = name.copy(error = FieldError.TooLong(max)))
    }

/** The EMI amount, unless it is a valid positive amount, in which case it is the principal core refused. */
private fun LoanEditUiState.amountRefused(): LoanEditUiState =
    if (emiAmount.checkAmount().positive().value == null || principal.text.isBlank()) {
        copy(emiAmount = emiAmount.copy(error = FieldError.InvalidAmount))
    } else {
        copy(principal = principal.copy(error = FieldError.InvalidAmount))
    }

/** This state with Pays from marked unavailable when [what] is an account, or null for any other record. */
private fun LoanEditUiState.unavailable(what: String): LoanEditUiState? =
    if (what == ACCOUNT) copy(accountError = FieldError.Unavailable) else null
