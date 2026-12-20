package dev.imagh.pft.app.ui.loans

import dev.imagh.pft.app.ui.common.MomentWords
import java.time.LocalDate

/**
 * The titles of a loan's history entries.
 *
 * @property created the loan was added.
 * @property edited a field changed.
 * @property closed the loan was closed.
 * @property reopened a closed loan was opened again.
 * @property deleted it was deleted.
 * @property restored it was brought back.
 */
internal class LoanHistoryTitles(
    val created: String,
    val edited: String,
    val closed: String,
    val reopened: String,
    val deleted: String,
    val restored: String,
)

/**
 * The labels of the fields that say which loan it is.
 *
 * @property lender who lent the money.
 * @property name what the user calls the loan.
 * @property account the loan account's last four digits.
 */
internal class LoanHistoryLabels(
    val lender: String,
    val name: String,
    val account: String,
)

/**
 * The labels of the loan's terms: the money and the dates. The first EMI date and the EMIs paid before tracking are
 * fixed once a loan is added, so only a creation names them.
 *
 * @property emi the monthly instalment.
 * @property tenure how many EMIs there are in all.
 * @property principal the amount borrowed.
 * @property rate the yearly interest rate.
 * @property firstEmi the date of the first EMI.
 * @property emisPaid how many EMIs were paid before the loan was added.
 */
internal class LoanHistoryTermLabels(
    val emi: String,
    val tenure: String,
    val principal: String,
    val rate: String,
    val firstEmi: String,
    val emisPaid: String,
)

/**
 * How a stored value reads.
 *
 * @property unknown the text of an amount, a number, a date or a digit string that cannot be read, so no raw value is
 *   ever shown.
 * @property none the text of a field that is not set (the missing side of a change).
 * @property months a tenure with its unit ("240 months", "1 month"), from the count.
 * @property percent a rate with its sign ("8.55%"), from the rate's text.
 * @property day a day with its year, as the locale writes it ("Jan 5, 2023").
 * @property fragment the loan account's last four digits as the detail shows them ("··1234").
 */
internal class LoanHistoryValues(
    val unknown: String,
    val none: String,
    val months: (Int) -> String,
    val percent: (String) -> String,
    val day: (LocalDate) -> String,
    val fragment: (String) -> String,
)

/**
 * How a line is phrased.
 *
 * @property change a changed field: the label, the old value and the new one ("EMI ₹24,500.00 → ₹25,000.00").
 * @property fact a field with a value and no old one ("Lender HDFC Bank"), for a loan that was added.
 */
internal class LoanHistoryPhrases(
    val change: (String, String, String) -> String,
    val fact: (String, String) -> String,
)

/**
 * The words and formats a loan's history needs, already translated by the screen, so [LoanHistoryMapper] stays a pure
 * function and a test needs no resources (the same split as `BudgetHistoryTexts`).
 *
 * @property titles the entries' titles.
 * @property labels the field labels.
 * @property terms the labels of the loan's terms.
 * @property values how a value reads.
 * @property phrases how a line is phrased.
 * @property moment how a moment and a person read, shared with the other histories.
 */
internal class LoanHistoryTexts(
    val titles: LoanHistoryTitles,
    val labels: LoanHistoryLabels,
    val terms: LoanHistoryTermLabels,
    val values: LoanHistoryValues,
    val phrases: LoanHistoryPhrases,
    val moment: MomentWords,
)
