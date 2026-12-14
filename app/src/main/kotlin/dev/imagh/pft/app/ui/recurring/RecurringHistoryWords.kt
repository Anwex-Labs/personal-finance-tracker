package dev.imagh.pft.app.ui.recurring

import android.content.res.Resources
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import dev.imagh.pft.R
import dev.imagh.pft.app.ui.common.MomentWords
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The rule history's words in the current locale, rebuilt when it changes: the strings come from resources, the days
 * and end dates are formatted by the locale's own best pattern, and the moments use [moment] (the transaction
 * history's, in the user's zone), so [RecurringHistoryMapper] stays a pure function.
 */
@Composable
internal fun recurringHistoryTexts(moment: MomentWords): RecurringHistoryTexts {
    val resources = LocalContext.current.resources
    // Read so a locale change rebuilds the words.
    val locale = LocalConfiguration.current.locales[0]
    return remember(resources, locale, moment) { buildRecurringHistoryTexts(resources, locale, moment) }
}

/**
 * The rule history's words over [resources] and [locale]; a function over plain arguments, so a test needs no
 * Compose.
 */
internal fun buildRecurringHistoryTexts(
    resources: Resources,
    locale: Locale,
    moment: MomentWords,
): RecurringHistoryTexts =
    RecurringHistoryTexts(
        titles = titles(resources),
        labels = labels(resources),
        values = values(resources, locale),
        outcomes =
            RecurringHistoryOutcomes(
                addedAutomatically = resources.getString(R.string.recurring_history_added_automatically),
                confirmed = resources.getString(R.string.recurring_history_confirmed),
                skipped = resources.getString(R.string.recurring_history_skipped),
                waiting = resources.getString(R.string.recurring_history_waiting),
            ),
        phrases =
            RecurringHistoryPhrases(
                change = { label, from, to -> resources.getString(R.string.history_change, label, from, to) },
                fact = { label, value -> resources.getString(R.string.history_fact, label, value) },
                dated = { day, outcome -> resources.getString(R.string.recurring_history_dated, day, outcome) },
            ),
        moment = moment,
    )

private fun titles(resources: Resources) =
    RecurringHistoryTitles(
        created = resources.getString(R.string.history_created),
        edited = resources.getString(R.string.history_edited),
        deleted = resources.getString(R.string.history_deleted),
        restored = resources.getString(R.string.history_restored),
        status =
            RecurringHistoryStatusTitles(
                paused = resources.getString(R.string.recurring_history_paused),
                cancelled = resources.getString(R.string.recurring_history_cancelled),
                resumed = resources.getString(R.string.recurring_history_resumed),
                resumedSkipping = {
                    resources.getQuantityString(R.plurals.recurring_history_resumed_skipping, it, it)
                },
            ),
    )

private fun labels(resources: Resources) =
    RecurringHistoryLabels(
        name = resources.getString(R.string.recurring_name_label),
        amount = resources.getString(R.string.recurring_amount_label),
        account = resources.getString(R.string.transaction_account_label),
        toAccount = resources.getString(R.string.transaction_to_label),
        category = resources.getString(R.string.recurring_fact_category),
        other =
            RecurringHistoryOtherLabels(
                tags = resources.getString(R.string.recurring_fact_tags),
                endsOn = resources.getString(R.string.recurring_ends_on_label),
                dateCount = resources.getString(R.string.recurring_count_label),
                mode = resources.getString(R.string.recurring_mode_label),
                status = resources.getString(R.string.recurring_history_status),
            ),
    )

/** A day is written without its year, an end date with it, each in the locale's own order. */
private fun values(
    resources: Resources,
    locale: Locale,
): RecurringHistoryValues {
    val withYear = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "dMMMy"), locale)
    val withoutYear = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "dMMM"), locale)
    return RecurringHistoryValues(
        unknown = resources.getString(R.string.history_unknown),
        none = resources.getString(R.string.history_none),
        day = { withoutYear.format(it) },
        date = { withYear.format(it) },
        mode = { resources.getString(modeLabel(it)) },
    )
}
