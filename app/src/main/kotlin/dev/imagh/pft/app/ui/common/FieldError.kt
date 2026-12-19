package dev.imagh.pft.app.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.imagh.pft.R

/**
 * Why one form field is not acceptable, as the UI states it (never as free text, so a field error
 * cannot carry what the user typed). Rendered by [message] from string resources, which every field
 * block uses.
 *
 * Later slices add their own cases here when a field kind needs one (a date); [message] and
 * `LedgerError.toFieldError()` are exhaustive, so a new case fails compilation until it has both.
 */
sealed interface FieldError {
    /** The field is empty or only whitespace. */
    data object Required : FieldError

    /** The field is longer than [max] characters (after trimming). */
    data class TooLong(
        val max: Int,
    ) : FieldError

    /** The last-four identifier is not exactly four digits. */
    data object InvalidLastFour : FieldError

    /** An amount field's text is not an amount: a sign, letters, a third decimal, bad grouping, or over the limit. */
    data object InvalidAmount : FieldError

    /** A transfer's two accounts are the same one. */
    data object SameAccount : FieldError

    /** Another record of the same kind already has this name (ignoring case); see `LedgerError.DuplicateName`. */
    data object Duplicate : FieldError

    /** A percentage field's text is not a whole number from 1 to 100 (ASCII digits only). */
    data object InvalidPercent : FieldError

    /** A range's end date is before its start date. */
    data object EndsBeforeStart : FieldError

    /** More than [max] things were chosen where at most [max] may be. */
    data class TooMany(
        val max: Int,
    ) : FieldError

    /** A whole-number field's text is not an ASCII whole number from [min] to [max] (inclusive). */
    data class OutOfRange(
        val min: Int,
        val max: Int,
    ) : FieldError

    /** A chosen account, category or tag can no longer be used: archived, deleted or gone since the form opened. */
    data object Unavailable : FieldError

    /** A first date is more than [days] days before today (a new recurring rule's limit). */
    data class StartTooOld(
        val days: Int,
    ) : FieldError

    /** A field of the loan form that has its own message (see [message]). */
    sealed interface LoanFieldError : FieldError

    /** A loan's interest rate is not a percentage from 0 to 100 with at most two decimals (the loan form). */
    data object InvalidRate : LoanFieldError

    /**
     * A new loan's first unpaid EMI is further back than a schedule can start (the same limit as
     * [StartTooOld]), so the user is asked to say how many EMIs were already paid; shown on that field.
     */
    data object SetEmisPaid : LoanFieldError
}

/** The text the user reads for this error, from string resources (never from typed content). */
@Composable
internal fun FieldError.message(): String =
    when (this) {
        FieldError.Required -> stringResource(R.string.field_required)
        is FieldError.TooLong -> stringResource(R.string.field_too_long, max)
        FieldError.InvalidLastFour -> stringResource(R.string.field_invalid_last_four)
        FieldError.InvalidAmount -> stringResource(R.string.field_invalid_amount)
        FieldError.Duplicate -> stringResource(R.string.field_duplicate)
        FieldError.SameAccount -> stringResource(R.string.field_same_account)
        FieldError.InvalidPercent -> stringResource(R.string.field_invalid_percent)
        FieldError.EndsBeforeStart -> stringResource(R.string.field_ends_before_start)
        is FieldError.TooMany -> stringResource(R.string.field_too_many, max)
        is FieldError.OutOfRange -> stringResource(R.string.field_out_of_range, min, max)
        FieldError.Unavailable -> stringResource(R.string.field_unavailable)
        is FieldError.StartTooOld -> stringResource(R.string.field_start_too_old, days)
        is FieldError.LoanFieldError -> loanMessage()
    }

@Composable
private fun FieldError.LoanFieldError.loanMessage(): String =
    when (this) {
        FieldError.InvalidRate -> stringResource(R.string.field_invalid_rate)
        FieldError.SetEmisPaid -> stringResource(R.string.field_set_emis_paid)
    }
