package dev.imagh.pft.recurring.loan

import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.recurring.RuleMode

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
