package dev.imagh.pft.app.ui.loans

import android.content.res.Resources
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import dev.imagh.pft.R
import dev.imagh.pft.recurring.RuleMode
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The words of the loan detail that [LoanTexts] does not already have, already in the current locale, so
 * [LoanDetailMapper] stays a pure function of data (the split `RecurringDetailWords` makes). Amounts arrive formatted
 * by `PaiseFormat`; every function takes the pieces and returns one fragment.
 *
 * @property labels the facts' labels.
 * @property progress the fragments of the progress line.
 * @property lines the other lines the screen says: the hero's caption, the note under the meter, the next EMI and the
 *   count of earlier EMIs.
 * @property values the facts' values that are words, not data.
 * @property dates a day and a month as the locale writes them.
 */
internal class LoanDetailWords(
    val labels: LoanFactLabels,
    val progress: ProgressWords,
    val lines: LineWords,
    val values: LoanFactValues,
    val dates: DateWords,
)

/**
 * The lines of the detail that are neither a fact nor the progress line.
 *
 * @property perMonth the hero's caption, "a month".
 * @property beforeTracking "Includes 36 EMIs paid before tracking", from the count.
 * @property nextEmi "Next EMI Jan 5, 2027", from a formatted date.
 * @property earlier "and 12 earlier", from how many EMIs are not listed.
 */
internal class LineWords(
    val perMonth: String,
    val beforeTracking: (Int) -> String,
    val nextEmi: (String) -> String,
    val earlier: (Int) -> String,
)

/**
 * A date as the locale writes it.
 *
 * @property day a day ("Jan 5, 2023").
 * @property monthYear a month ("Dec 2042").
 */
internal class DateWords(
    val day: (LocalDate) -> String,
    val monthYear: (LocalDate) -> String,
)

/** The labels of the loan detail's facts. */
internal class LoanFactLabels(
    val lender: String,
    val principal: String,
    val rate: String,
    val firstEmi: String,
    val tenure: String,
    val schedule: String,
)

/**
 * The fragments of the progress line ("38 of 240 EMIs paid · ₹50,50,000.00 left · last EMI Dec 2042").
 *
 * @property paidOf "38 of 240 EMIs paid", from the EMIs paid and the tenure.
 * @property paid "2 EMIs paid", for a loan with no tenure, from the EMIs paid.
 * @property left "₹50,50,000.00 left", from the formatted amount.
 * @property lastEmi "last EMI Dec 2042", from a formatted month.
 * @property tenureNotSet "Tenure not set", said after [paid] when there is no tenure to measure against.
 */
internal class ProgressWords(
    val paidOf: (paid: Int, tenure: Int) -> String,
    val paid: (paid: Int) -> String,
    val left: (amount: String) -> String,
    val lastEmi: (month: String) -> String,
    val tenureNotSet: String,
)

/**
 * The facts' values that are words or are built from data.
 *
 * @property tenure "240 months", from the tenure.
 * @property rate "8.55%", from the formatted rate.
 * @property schedule "Pays from HDFC Savings · asks you", from the account's name and how an EMI is handled.
 * @property mode "asks you" or "adds automatically".
 * @property fragment "··1234", from the loan account's last four digits.
 * @property unknownAccount the paying account has no record.
 */
internal class LoanFactValues(
    val tenure: (Int) -> String,
    val rate: (String) -> String,
    val schedule: (account: String, mode: String) -> String,
    val mode: (RuleMode) -> String,
    val fragment: (String) -> String,
    val unknownAccount: String,
)

/** A day as the locale writes it, from the same skeleton the loan form's date field uses. */
private const val DAY_SKELETON = "yMMMd"

/** A month and year as the locale writes them. */
private const val MONTH_SKELETON = "yMMM"

/**
 * The loan detail's words, built over [resources] and [locale]. A function over plain arguments (the screen's
 * composable passes the current ones and remembers the result), so a test builds the real words without Compose.
 */
internal fun loanDetailWords(
    resources: Resources,
    locale: Locale,
): LoanDetailWords {
    val day = formatter(locale, DAY_SKELETON)
    val month = formatter(locale, MONTH_SKELETON)
    return LoanDetailWords(
        labels =
            LoanFactLabels(
                lender = resources.getString(R.string.loan_detail_lender),
                principal = resources.getString(R.string.loan_detail_principal),
                rate = resources.getString(R.string.loan_detail_rate),
                firstEmi = resources.getString(R.string.loan_detail_first_emi),
                tenure = resources.getString(R.string.loan_detail_tenure),
                schedule = resources.getString(R.string.loan_detail_schedule),
            ),
        progress =
            ProgressWords(
                paidOf = { paid, tenure -> resources.getString(R.string.loan_detail_paid_of, paid, tenure) },
                paid = { resources.getQuantityString(R.plurals.loan_detail_paid, it, it) },
                left = { resources.getString(R.string.loan_detail_left, it) },
                lastEmi = { resources.getString(R.string.loan_detail_last_emi, it) },
                tenureNotSet = resources.getString(R.string.loan_detail_tenure_not_set),
            ),
        lines =
            LineWords(
                perMonth = resources.getString(R.string.loan_detail_a_month),
                beforeTracking = { resources.getQuantityString(R.plurals.loan_detail_before_tracking, it, it) },
                nextEmi = { resources.getString(R.string.loan_detail_next_emi, it) },
                earlier = { resources.getString(R.string.loan_detail_earlier, it) },
            ),
        values =
            LoanFactValues(
                tenure = { resources.getQuantityString(R.plurals.loan_detail_tenure_months, it, it) },
                rate = { resources.getString(R.string.loan_detail_percent, it) },
                schedule = { account, mode -> resources.getString(R.string.loan_detail_schedule_value, account, mode) },
                mode = {
                    resources.getString(
                        when (it) {
                            RuleMode.AUTO -> R.string.recurring_adds_automatically
                            RuleMode.CONFIRM -> R.string.recurring_asks_you
                        },
                    )
                },
                fragment = { resources.getString(R.string.loan_detail_fragment, it) },
                unknownAccount = resources.getString(R.string.transaction_unknown_account),
            ),
        dates = DateWords(day = day::format, monthYear = month::format),
    )
}

private fun formatter(
    locale: Locale,
    skeleton: String,
): DateTimeFormatter = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale)

/** The loan detail's words in the current locale, rebuilt when the resources or the locale change. */
@Composable
internal fun rememberLoanDetailWords(): LoanDetailWords {
    val resources = LocalContext.current.resources
    val locale = LocalConfiguration.current.locales[0]
    return remember(resources, locale) { loanDetailWords(resources, locale) }
}
