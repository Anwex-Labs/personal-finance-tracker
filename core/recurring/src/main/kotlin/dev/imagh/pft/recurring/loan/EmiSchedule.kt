package dev.imagh.pft.recurring.loan

import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.recurring.RuleMode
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
