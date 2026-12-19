package dev.imagh.pft.app.ui.loans

import dev.imagh.pft.app.ui.common.DigitsText
import dev.imagh.pft.ledger.loan.LoanLimits
import dev.imagh.pft.ledger.time.AnchoredDates
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.recurring.RecurringLimits
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.loan.emiAnchorDay
import dev.imagh.pft.recurring.schedule.Frequency
import dev.imagh.pft.recurring.schedule.OccurrenceEngine
import dev.imagh.pft.recurring.schedule.RecurrenceSchedule
import java.time.LocalDate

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
 * EMI older than core takes ([RecurringLimits.MAX_PAST_START_DAYS]; the save says why, on EMIs already paid).
 *
 * The dates come from the one engine core's catch-up uses (`OccurrenceEngine`), over the same schedule
 * `EmiRuleWriter.create` builds: the start `AnchoredDates.monthsFrom(firstEmiDate, emisPaid)`, monthly, with the
 * first EMI's day kept when a short month clamped the start, and the tenure less the EMIs paid as its count. No date
 * maths of its own.
 */
internal fun LoanEditUiState.preview(): LoanSchedulePreview? =
    if (!loaded ||
        editing ||
        !tracking
    ) {
        null
    } else {
        previewOrNull()
    }

private fun LoanEditUiState.previewOrNull(): LoanSchedulePreview? {
    val first = firstEmiOn
    val day = today
    val terms = emiTerms()
    return if (first == null || day == null || terms == null) {
        null
    } else {
        val start = AnchoredDates.monthsFrom(first, terms.paid.toLong())
        if (start.isTooOld(day)) null else previewOf(first, start, terms, day)
    }
}

private fun LoanEditUiState.previewOf(
    first: LocalDate,
    start: LocalDate,
    terms: EmiTerms,
    today: LocalDate,
): LoanSchedulePreview? {
    val schedule =
        RecurrenceSchedule(
            Frequency.MONTHLY,
            1,
            start,
            null,
            terms.tenure?.minus(terms.paid),
            anchorDay = emiAnchorDay(first, start),
        )
    return try {
        LoanSchedulePreview(start, OccurrenceEngine.dueDates(schedule, start, today).size, mode)
    } catch (_: LedgerError.InvalidRange) {
        // A date outside core's years: no schedule, so no preview.
        null
    }
}

/**
 * True when this new loan's schedule would start more than [RecurringLimits.MAX_PAST_START_DAYS] days before [today]:
 * the one meaning of core's `InvalidRange` the user can fix by setting EMIs already paid (see [refusedBy]). False for
 * an edit, with tracking off, or while the first date or "EMIs already paid" is not a usable value.
 */
internal fun LoanEditUiState.startsTooLongAgo(today: LocalDate): Boolean {
    val first = firstEmiOn
    val paid = DigitsText.parseBounded(emisPaid.text, 0..LoanLimits.MAX_TENURE_MONTHS)
    return !editing &&
        tracking &&
        first != null &&
        paid != null &&
        AnchoredDates.monthsFrom(first, paid.toLong()).isTooOld(today)
}

/** The same test core makes: a start before `today - MAX_PAST_START_DAYS`. */
private fun LocalDate.isTooOld(today: LocalDate): Boolean =
    isBefore(today.minusDays(RecurringLimits.MAX_PAST_START_DAYS.toLong()))

/** The tenure and EMIs already paid as numbers, or null when either is not valid (blank tenure is none). */
private fun LoanEditUiState.emiTerms(): EmiTerms? {
    val tenureText = tenure.text
    val tenureValue = DigitsText.parseBounded(tenureText, 1..LoanLimits.MAX_TENURE_MONTHS)
    // Core: EMIs paid are below the tenure, and at most 600 when there is none.
    val mostPaid = (tenureValue ?: (LoanLimits.MAX_TENURE_MONTHS + 1)) - 1
    val paidValue = DigitsText.parseBounded(emisPaid.text, 0..mostPaid)
    val tenureBad = tenureText.isNotBlank() && tenureValue == null
    return if (tenureBad || paidValue == null) null else EmiTerms(paidValue, tenureValue)
}
