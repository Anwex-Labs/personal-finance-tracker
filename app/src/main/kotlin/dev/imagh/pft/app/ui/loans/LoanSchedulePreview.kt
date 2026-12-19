package dev.imagh.pft.app.ui.loans

import dev.imagh.pft.app.ui.common.DigitsText
import dev.imagh.pft.ledger.loan.LoanLimits
import dev.imagh.pft.ledger.time.AnchoredDates
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.recurring.RecurringLimits
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.loan.emiRecurrence
import dev.imagh.pft.recurring.schedule.OccurrenceEngine
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * What the loan form says under the schedule (slice F6b, plan FD13): "First EMI to track: 5 Jan 2026" and how many
 * past EMIs wait.
 *
 * @property firstTracked the first EMI not yet paid, which the schedule starts on.
 * @property pastDue how many EMIs are already due, from [firstTracked] through today (what saving hands to the
 *   catch-up: they wait in Needs you for "Ask me first", or are added for "Add automatically").
 * @property mode what happens to those EMIs.
 */
internal data class LoanSchedulePreview(
    val firstTracked: LocalDate,
    val pastDue: Int,
    val mode: RuleMode,
)

/** The terms of a loan the schedule is worked out from: EMIs already paid, and the tenure when there is one. */
private class EmiTerms(
    val paid: Int,
    val tenure: Int?,
)

/**
 * The preview of this form, or null while there is nothing true to say: not loaded, an edit (its schedule exists
 * already), tracking off, a tenure or "EMIs already paid" that is not valid (the field says why), or a first unpaid
 * EMI older than core takes ([RecurringLimits.MAX_PAST_START_DAYS]; the save says why, on EMIs already paid, or, for a
 * loan given its schedule late, the form says [LoanEditUiState.scheduleTooOld]).
 *
 * In [LoanEditUiState.scheduleMode] the loan's linked EMIs count as paid, as core's `addSchedule` counts them.
 *
 * The dates come from the one function core builds the rule from (`emiRecurrence`) and the one engine core's catch-up
 * uses (`OccurrenceEngine`): the start `AnchoredDates.monthsFrom(firstEmiDate, paid)`, monthly, with the first EMI's
 * day kept when a short month clamped the start, and the tenure less the EMIs paid as its count. No date maths of its
 * own.
 */
internal fun LoanEditUiState.preview(): LoanSchedulePreview? = if (!loaded || !writesSchedule) null else previewOrNull()

/** This form is about to write a schedule: a new loan's, or a late one for an existing loan, with tracking on. */
private val LoanEditUiState.writesSchedule: Boolean get() = tracking && (!editing || scheduleMode)

private fun LoanEditUiState.previewOrNull(): LoanSchedulePreview? {
    val first = firstEmiOn
    val day = today
    val terms = emiTerms()
    return if (first == null || day == null || terms == null) null else previewOf(first, terms, day)
}

private fun LoanEditUiState.previewOf(
    first: LocalDate,
    terms: EmiTerms,
    today: LocalDate,
): LoanSchedulePreview? =
    try {
        val schedule = emiRecurrence(first, terms.tenure, terms.paid)
        if (schedule.start.isTooOld(today)) {
            null
        } else {
            LoanSchedulePreview(schedule.start, OccurrenceEngine.dueDates(schedule, schedule.start, today).size, mode)
        }
    } catch (_: LedgerError.InvalidRange) {
        // Nothing left to schedule (the EMIs paid reach the tenure) or a date outside core's years: no preview.
        null
    }

/**
 * True when this schedule would start more than [RecurringLimits.MAX_PAST_START_DAYS] days before [today]: the one
 * meaning of core's `InvalidRange` the form can tell (see [refusedBy]). It is the user's to fix on a new loan, by
 * setting EMIs already paid, and is only said, not fixable, in [LoanEditUiState.scheduleMode] (where the paid count is
 * fixed and the loan's linked EMIs count too). False for an edit, with tracking off, or while the first date or "EMIs
 * already paid" is not a usable value.
 */
internal fun LoanEditUiState.startsTooLongAgo(today: LocalDate): Boolean = scheduleStart()?.isTooOld(today) == true

/**
 * The first EMI this form's schedule would track, as core starts it (`AnchoredDates.monthsFrom(firstEmiDate, paid)`),
 * or null when it has none to start: an edit that is not adding a schedule, tracking off, or a first date or "EMIs
 * already paid" that is not a usable value. In [LoanEditUiState.scheduleMode] [LoanEditUiState.linkedEmis] are paid
 * too.
 */
private fun LoanEditUiState.scheduleStart(): LocalDate? {
    val first = firstEmiOn
    val paid = DigitsText.parseBounded(emisPaid.text, 0..LoanLimits.MAX_TENURE_MONTHS)
    return if (first == null || paid == null || !writesSchedule) {
        null
    } else {
        AnchoredDates.monthsFrom(first, paid.toLong() + linkedEmis)
    }
}

/**
 * How many EMIs a loan's schedule starts after: the calendar months from the first EMI's month to the schedule's start
 * month (the first EMI date is fixed once a loan exists, plan §12 Q4, and the start is `monthsFrom(firstEmiDate, n)`,
 * which is `n` months on). It is the EMIs paid before tracking plus any linked when the schedule was added late. Core's
 * `EmiRuleWriter.sync` reads the same number to count the schedule's EMIs.
 */
internal fun emisBeforeSchedule(
    firstEmiDate: LocalDate,
    scheduleStart: LocalDate,
): Int = ChronoUnit.MONTHS.between(firstEmiDate.withDayOfMonth(1), scheduleStart.withDayOfMonth(1)).toInt()

/** The same test core makes: a start before `today - MAX_PAST_START_DAYS`. */
private fun LocalDate.isTooOld(today: LocalDate): Boolean =
    isBefore(today.minusDays(RecurringLimits.MAX_PAST_START_DAYS.toLong()))

/**
 * The tenure and EMIs paid as numbers, or null when either is not valid (blank tenure is none). The paid count is the
 * "EMIs already paid" field plus, when giving a loan its schedule, the loan's linked EMIs (more than the tenure leaves
 * is for `emiRecurrence` to refuse).
 */
private fun LoanEditUiState.emiTerms(): EmiTerms? {
    val tenureText = tenure.text
    val tenureValue = DigitsText.parseBounded(tenureText, 1..LoanLimits.MAX_TENURE_MONTHS)
    // Core: EMIs paid are below the tenure, and at most 600 when there is none.
    val mostPaid = (tenureValue ?: (LoanLimits.MAX_TENURE_MONTHS + 1)) - 1
    val paidValue = DigitsText.parseBounded(emisPaid.text, 0..mostPaid)
    val tenureBad = tenureText.isNotBlank() && tenureValue == null
    return if (tenureBad || paidValue == null) null else EmiTerms(paidValue + linkedEmis, tenureValue)
}
