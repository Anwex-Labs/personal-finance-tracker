package dev.imagh.pft.recurring.loan

import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.time.AnchoredDates
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.schedule.Frequency
import dev.imagh.pft.recurring.schedule.RecurrenceSchedule
import java.time.LocalDate

/**
 * What the user chooses for a loan's EMI schedule (slice F, plan FD10): the account the EMIs are paid from and
 * whether each one is logged by itself or waits to be confirmed. Everything else about the schedule (the dates,
 * the amount, the number of EMIs, the name and the category) comes from the loan, so there is nothing else to
 * ask: see [EmiRuleWriter.create].
 *
 * @property accountId the account each EMI leaves; checked live and unarchived when the schedule is created or
 *   this changes.
 * @property mode AUTO logs each EMI as an unverified expense; CONFIRM (the default the form offers, plan §12 Q11)
 *   waits for the user.
 */
data class EmiSchedule(
    val accountId: AccountId,
    val mode: RuleMode,
)

/**
 * The anchor day of a loan's EMI rule: the day of [firstEmiDate] when a short month clamped the schedule's [start]
 * to an earlier day (31 Oct 2025 with 4 EMIs paid starts on 28 Feb 2026, so the anchor is 31), else null. A start on
 * the first EMI's day needs none, because the schedule refuses an anchor equal to its start's day (one form for one
 * schedule). The one rule behind [EmiRuleWriter.create] and the loan form's preview.
 *
 * @param firstEmiDate the loan's first EMI date.
 * @param start `AnchoredDates.monthsFrom(firstEmiDate, emisBeforeTracking)`, the schedule's first date.
 */
fun emiAnchorDay(
    firstEmiDate: LocalDate,
    start: LocalDate,
): Int? = firstEmiDate.dayOfMonth.takeIf { it > start.dayOfMonth }

/**
 * The monthly recurrence of a loan's EMIs once [paid] of them are paid: the one function behind the rule
 * [EmiRuleWriter.create] writes and the loan form's preview, so what the form says is what catch-up does.
 * - **start** `AnchoredDates.monthsFrom(firstEmiDate, paid)`: the first schedule date not yet matched by an EMI;
 * - **anchor day** [emiAnchorDay]: the first EMI's day, kept when a short month clamped the start;
 * - **count** `tenureMonths - paid`, or none with no tenure.
 *
 * [paid] is the number of EMIs already there, by count and not by date (an EMI paid a few days early or late must
 * not shift the next date): the loan's `emisBeforeTracking` plus the live EMIs linked to it
 * (`LoanLinks.emiCount`). A new loan has none linked, so it passes `emisBeforeTracking`.
 *
 * @param firstEmiDate the loan's first EMI date.
 * @param tenureMonths how many EMIs there are in all, or null.
 * @param paid how many EMIs are already paid, 0 or more.
 * @return the validated schedule.
 * @throws LedgerError.InvalidRange if nothing is left to schedule ([paid] is at or past the tenure) or the dates
 *   are outside years 1 to 9999. The message is fixed and names no date.
 */
fun emiRecurrence(
    firstEmiDate: LocalDate,
    tenureMonths: Int?,
    paid: Int,
): RecurrenceSchedule {
    require(paid >= 0) { "EMIs paid cannot be negative" }
    val start = AnchoredDates.monthsFrom(firstEmiDate, paid.toLong())
    return RecurrenceSchedule(
        Frequency.MONTHLY,
        1,
        start,
        null,
        tenureMonths?.minus(paid),
        anchorDay = emiAnchorDay(firstEmiDate, start),
    ).validated()
}
