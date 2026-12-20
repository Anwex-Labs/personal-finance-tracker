package dev.imagh.pft.app.ui.loans

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import dev.imagh.pft.R

/**
 * The words of the Loans screen's rows and subtitle, already in the current locale, so [LoanRowMapper] stays a pure
 * function of data (the split `RecurringTexts` and `BudgetTexts` make). Amounts arrive formatted by `PaiseFormat`;
 * every function takes the pieces and returns one fragment.
 *
 * @property row the fragments of a row's second line and of its meter.
 * @property status the pills. Each is a word, so a status is never colour alone.
 * @property openCount the screen's subtitle, "3 open", from the number of open loans ("All paid" ones included).
 * @property noneYet the subtitle when there are no loans at all, open or closed.
 * @property leftToPay the caption under an open loan's figure ("left to pay"); TalkBack says it in place of the
 *   word "Balance".
 */
internal class LoanTexts(
    val row: RowWords,
    val status: StatusWords,
    val openCount: (Int) -> String,
    val noneYet: String,
    val leftToPay: String,
)

/**
 * The fragments of a loan row.
 *
 * @property aMonth "₹25,000.00 a month", from the formatted EMI.
 * @property paidOf "38 of 240 paid", from the EMIs paid and the tenure.
 * @property paid "2 paid", for a loan with no tenure, from the EMIs paid.
 * @property meterLabel what a screen reader says of the meter ("Progress 15%"), from the percentage. It repeats
 *   nothing the row's text says (no name, no amount, no count), so the row reads each thing once.
 */
internal class RowWords(
    val aMonth: (amount: String) -> String,
    val paidOf: (paid: Int, tenure: Int) -> String,
    val paid: (paid: Int) -> String,
    val meterLabel: (percent: Int) -> String,
)

/**
 * The status pills of a loan row.
 *
 * @property allPaid the pill of an open loan whose EMIs are all paid.
 * @property closed the pill of a closed loan.
 */
internal class StatusWords(
    val allPaid: String,
    val closed: String,
)

/**
 * The loan words, built over [resources]. A function over plain arguments (the screen's composable passes the
 * current ones and remembers the result), so a test builds the real words without Compose.
 */
internal fun loanTexts(resources: Resources): LoanTexts =
    LoanTexts(
        row =
            RowWords(
                aMonth = { resources.getString(R.string.loans_a_month, it) },
                paidOf = { paid, tenure -> resources.getString(R.string.loans_paid_of, paid, tenure) },
                paid = { resources.getString(R.string.loans_paid, it) },
                meterLabel = { resources.getString(R.string.loans_meter_label, it) },
            ),
        status =
            StatusWords(
                allPaid = resources.getString(R.string.loans_all_paid),
                closed = resources.getString(R.string.loans_closed),
            ),
        openCount = { resources.getString(R.string.loans_open_count, it) },
        noneYet = resources.getString(R.string.loans_none_yet),
        leftToPay = resources.getString(R.string.loans_left_to_pay),
    )

/** The loan words in the current locale, rebuilt when the resources change. [loanTexts] does the work. */
@Composable
internal fun rememberLoanTexts(): LoanTexts {
    val resources = LocalContext.current.resources
    return remember(resources) { loanTexts(resources) }
}
