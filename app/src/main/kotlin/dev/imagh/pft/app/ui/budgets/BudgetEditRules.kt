package dev.imagh.pft.app.ui.budgets

import dev.imagh.pft.app.ui.common.DigitsText
import dev.imagh.pft.app.ui.common.FieldCheck
import dev.imagh.pft.app.ui.common.FieldError
import dev.imagh.pft.app.ui.common.FieldState
import dev.imagh.pft.budget.BudgetLimits
import dev.imagh.pft.budget.CountingMode
import dev.imagh.pft.budget.period.PeriodType
import java.time.LocalDate

/** Basis points in one whole percent: the form takes whole percents and stores basis points. */
private const val BPS_PER_PERCENT = 100

/** The smallest alert level the form accepts: 1%. */
private const val MIN_PERCENT = 1

/** The largest alert level: 100%, which is core's own maximum. */
private const val MAX_PERCENT = BudgetLimits.MAX_ALERT_THRESHOLD_BPS / BPS_PER_PERCENT

/**
 * The "Starts on" a period type opens with (plan BD12): the 1st of this month for monthly, 1 January of this year
 * for yearly, and today for the others (weekly, Fixed dates and No end).
 */
internal fun PeriodType.defaultStart(today: LocalDate): LocalDate =
    when (this) {
        PeriodType.MONTHLY -> today.withDayOfMonth(1)
        PeriodType.YEARLY -> LocalDate.of(today.year, 1, 1)
        PeriodType.WEEKLY,
        PeriodType.CUSTOM,
        PeriodType.NONE,
        -> today
    }

/** The "Ends on" Fixed dates opens with: a month after [this], inclusive (1 Nov to 30 Nov). */
internal fun LocalDate.defaultEnd(): LocalDate = plusMonths(1).minusDays(1)

/**
 * This state after [change] (plan BD12). Every change clears the save-failed message. A change to what is fixed once
 * a budget exists (period, dates, counting mode) does nothing while [BudgetEditUiState.editing], and the scope
 * changes do nothing for a MANUAL budget, which has none.
 */
internal fun BudgetEditUiState.after(change: BudgetEditChange): BudgetEditUiState {
    val next =
        when (change) {
            is BudgetEditChange.Name -> copy(name = name.edit(change.text))
            is BudgetEditChange.Limit -> copy(limit = limit.edit(change.text))
            is BudgetEditChange.AlertAt -> copy(alertAt = alertAt.edit(change.text))
            is BudgetEditChange.Period,
            is BudgetEditChange.StartsOn,
            is BudgetEditChange.EndsOn,
            is BudgetEditChange.Counting,
            -> if (editing) this else afterFixedField(change)
            is BudgetEditChange.ScopeChosen,
            is BudgetEditChange.Categories,
            is BudgetEditChange.Tags,
            -> if (counting == CountingMode.AUTO) afterScopeChange(change) else this
        }
    return next.copy(saveFailed = false)
}

/** [change] to a field that is fixed once a budget exists; only reached when creating. */
private fun BudgetEditUiState.afterFixedField(change: BudgetEditChange): BudgetEditUiState =
    when (change) {
        is BudgetEditChange.Period -> withPeriod(change.type)
        is BudgetEditChange.StartsOn -> copy(startsOn = change.date, startsOnEdited = true, endsError = null)
        is BudgetEditChange.EndsOn ->
            if (periodType == PeriodType.CUSTOM) copy(endsOn = change.date, endsError = null) else this
        is BudgetEditChange.Counting -> withCounting(change.mode)
        else -> this
    }

/** [change] to the scope; only reached for a budget that counts by category. */
private fun BudgetEditUiState.afterScopeChange(change: BudgetEditChange): BudgetEditUiState =
    when (change) {
        is BudgetEditChange.ScopeChosen -> copy(scopeChosen = change.chosen, scopeError = null)
        is BudgetEditChange.Categories -> copy(categoryIds = change.ids, scopeError = null)
        is BudgetEditChange.Tags -> copy(tagIds = change.ids, scopeError = null)
        else -> this
    }

/**
 * The state with [type] chosen. "Starts on" follows the type until the user has picked a date; "Ends on" exists
 * for Fixed dates only (a default a month after the start) and is **dropped for every other type**, so a No end
 * budget never carries an end date.
 */
private fun BudgetEditUiState.withPeriod(type: PeriodType): BudgetEditUiState {
    val day = today ?: return this
    val start = if (startsOnEdited) startsOn ?: type.defaultStart(day) else type.defaultStart(day)
    val end = if (type == PeriodType.CUSTOM) endsOn ?: start.defaultEnd() else null
    return copy(periodType = type, startsOn = start, endsOn = end, endsError = null)
}

/** The state with counting [mode] chosen. MANUAL **drops the scope**: a manual budget never carries one. */
private fun BudgetEditUiState.withCounting(mode: CountingMode): BudgetEditUiState =
    when (mode) {
        CountingMode.AUTO -> copy(counting = mode)
        CountingMode.MANUAL ->
            copy(
                counting = mode,
                scopeChosen = false,
                categoryIds = emptySet(),
                tagIds = emptySet(),
                scopeError = null,
            )
    }

/**
 * Checks this field's text as an alert level: a whole percent from 1 to 100 written in ASCII digits.
 *
 * The text is read by [DigitsText.parseBounded] (trimmed, ASCII digits only, no overflow). Core checks the stored
 * basis points again.
 *
 * @return the percent and this state with no error; or a null value and [FieldError.Required] (blank) or
 *   [FieldError.InvalidPercent] (anything else). The text is never altered.
 */
internal fun FieldState.checkPercent(): FieldCheck<Int> {
    val percent = DigitsText.parseBounded(text, MIN_PERCENT..MAX_PERCENT)
    return when {
        text.isBlank() -> FieldCheck(null, copy(error = FieldError.Required))
        percent == null -> FieldCheck(null, copy(error = FieldError.InvalidPercent))
        else -> FieldCheck(percent, copy(error = null))
    }
}

/** The alert level in basis points, as the budget stores it. */
internal fun percentToBps(percent: Int): Int = percent * BPS_PER_PERCENT

/** The whole percent a stored alert level shows as (a level that is not a whole percent shows rounded down). */
internal fun bpsToPercent(bps: Int): Int = bps / BPS_PER_PERCENT
