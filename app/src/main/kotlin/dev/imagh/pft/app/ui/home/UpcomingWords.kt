package dev.imagh.pft.app.ui.home

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import dev.imagh.pft.R
import dev.imagh.pft.app.ui.recurring.RecurringTexts
import dev.imagh.pft.app.ui.recurring.recurringTexts
import java.util.Locale

/**
 * The words of Home's Upcoming section (plan ED15, ED16): the Recurring row's own words ([row]: "Due 1 Dec", the
 * Overdue and Today chips, the blocked reason) and the few the section adds.
 *
 * @property row the words of the Recurring screen's rows, which the Upcoming rows reuse.
 * @property title the section's title, "Upcoming".
 * @property seeAll the link when every date is already shown, "See all".
 * @property seeAllCount the link when more dates wait than rows are shown, "See all (4)".
 * @property inDays how far off a date that is not yet due is, "in 3 days" (a plural: "in 1 day").
 */
internal class UpcomingWords(
    val row: RecurringTexts,
    val title: String,
    val seeAll: String,
    val seeAllCount: (total: Int) -> String,
    val inDays: (days: Int) -> String,
)

/** The section's words from [resources], with dates in [locale]. */
internal fun upcomingWords(
    resources: Resources,
    locale: Locale,
): UpcomingWords =
    UpcomingWords(
        row = recurringTexts(resources, locale),
        title = resources.getString(R.string.home_upcoming),
        seeAll = resources.getString(R.string.home_see_all),
        seeAllCount = { resources.getString(R.string.home_upcoming_see_all_count, it) },
        inDays = { resources.getQuantityString(R.plurals.home_upcoming_in_days, it, it) },
    )

/**
 * The section's words in the current locale, rebuilt when the locale or the resources change; [upcomingWords] does the
 * work, so a test builds the same words without Compose.
 */
@Composable
internal fun rememberUpcomingWords(): UpcomingWords {
    val resources = LocalContext.current.resources
    val locale = LocalConfiguration.current.locales[0]
    return remember(resources, locale) { upcomingWords(resources, locale) }
}
