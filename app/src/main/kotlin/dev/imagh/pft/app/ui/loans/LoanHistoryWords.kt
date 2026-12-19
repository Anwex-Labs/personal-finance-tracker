package dev.imagh.pft.app.ui.loans

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import dev.imagh.pft.R
import dev.imagh.pft.app.ui.common.MomentWords

/**
 * The loan history's words in the current locale, rebuilt when it changes: the strings come from resources, the
 * labels, the tenure, the rate, the account digits and the days come from [words] (the detail's own), and the
 * moments use [moment] (the transaction history's, in the user's zone), so [LoanHistoryMapper] stays a pure function.
 */
@Composable
internal fun loanHistoryTexts(
    words: LoanDetailWords,
    moment: MomentWords,
): LoanHistoryTexts {
    val resources = LocalContext.current.resources
    // Read so a locale change rebuilds the words.
    val configuration = LocalConfiguration.current
    return remember(resources, configuration, words, moment) { buildLoanHistoryTexts(resources, words, moment) }
}

/** The loan history's words over [resources], [words] and [moment]; a plain function so a test needs no Compose. */
internal fun buildLoanHistoryTexts(
    resources: Resources,
    words: LoanDetailWords,
    moment: MomentWords,
): LoanHistoryTexts =
    LoanHistoryTexts(
        titles =
            LoanHistoryTitles(
                created = resources.getString(R.string.history_created),
                edited = resources.getString(R.string.history_edited),
                closed = resources.getString(R.string.loan_history_closed),
                reopened = resources.getString(R.string.loan_history_reopened),
                deleted = resources.getString(R.string.history_deleted),
                restored = resources.getString(R.string.history_restored),
            ),
        labels =
            LoanHistoryLabels(
                lender = words.labels.lender,
                name = resources.getString(R.string.loan_fact_name),
                account = resources.getString(R.string.loan_fact_account),
            ),
        terms =
            LoanHistoryTermLabels(
                emi = resources.getString(R.string.loan_history_emi),
                tenure = words.labels.tenure,
                principal = words.labels.principal,
                rate = words.labels.rate,
                firstEmi = words.labels.firstEmi,
                emisPaid = resources.getString(R.string.loan_emis_paid_label),
            ),
        values =
            LoanHistoryValues(
                unknown = resources.getString(R.string.history_unknown),
                none = resources.getString(R.string.history_none),
                months = words.values.tenure,
                percent = words.values.rate,
                day = words.dates.day,
                fragment = words.values.fragment,
            ),
        phrases =
            LoanHistoryPhrases(
                change = { label, from, to -> resources.getString(R.string.history_change, label, from, to) },
                fact = { label, value -> resources.getString(R.string.history_fact, label, value) },
            ),
        moment = moment,
    )
