package dev.imagh.pft.recurring

import dev.imagh.pft.money.Paise
import java.time.LocalDate

/**
 * What the user changed when confirming a date (plan ED9). A null keeps what the rule says: its amount, and
 * the due date as the transaction's date.
 *
 * @property amount the amount for this one transaction, or null for the rule's amount. Checked as any amount.
 * @property occurredOn the day the transaction happened, or null for the due date; the year must be 1 to 9999.
 */
data class ConfirmAdjust(
    val amount: Paise? = null,
    val occurredOn: LocalDate? = null,
)
