package dev.imagh.pft.app.ui.goals

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import dev.imagh.pft.R
import java.time.LocalDate

private const val DAY_SKELETON = "yMMMd"
private const val SHORT_DAY_SKELETON = "dMMM"

/**
 * The words of the goal detail that [GoalTexts] does not already have (the percentage, the unverified amount,
 * "Reached" and the meter's labels are taken from there), already in the current locale, so [GoalDetailMapper] stays
 * a pure function of data. Amounts arrive formatted by `PaiseFormat`.
 *
 * @property line the fragments of the line under the meter.
 * @property ofTarget "of ₹1,00,000.00", under the hero.
 * @property savedBefore "Includes ₹40,000.00 saved before tracking".
 * @property archived the header's second line for an archived goal.
 * @property contributions the words of the Contributions section.
 */
internal class GoalDetailWords(
    val line: GoalLineWords,
    val ofTarget: (target: String) -> String,
    val savedBefore: (amount: String) -> String,
    val archived: String,
    val contributions: ContributionWords,
)

/**
 * The words of the Contributions section.
 *
 * @property earlier "and 2 earlier", from how many contributions are not listed.
 * @property empty what the section says when there are none.
 * @property day a contribution's day on its row: "Dec 5", with the year only when it is not today's, as the other
 *   screens' short dates do.
 */
internal class ContributionWords(
    val earlier: (Int) -> String,
    val empty: String,
    val day: (date: LocalDate, today: LocalDate) -> String,
)

/**
 * The fragments of "55% · ₹45,000.00 to go · by 31 Mar 2027 · ₹11,250.00 a month" after the percentage.
 *
 * @property toGo "₹45,000.00 to go".
 * @property by "by 31 Mar 2027", the whole day of the target date, in the phone's order.
 * @property aMonth "₹11,250.00 a month".
 * @property datePassed said in place of the date once it has gone by.
 */
internal class GoalLineWords(
    val toGo: (amount: String) -> String,
    val by: (LocalDate) -> String,
    val aMonth: (amount: String) -> String,
    val datePassed: String,
)

/**
 * The goal detail's words, built over [resources]. A function over plain arguments (the screen's composable passes
 * the current ones and remembers the result), so a test builds the real words without Compose.
 */
internal fun goalDetailWords(resources: Resources): GoalDetailWords {
    val day = goalDateFormatter(resources, DAY_SKELETON)
    val shortDay = goalDateFormatter(resources, SHORT_DAY_SKELETON)
    return GoalDetailWords(
        line =
            GoalLineWords(
                toGo = { resources.getString(R.string.goal_detail_to_go, it) },
                by = { resources.getString(R.string.goals_by, day.format(it)) },
                aMonth = { resources.getString(R.string.goal_detail_a_month, it) },
                datePassed = resources.getString(R.string.goal_detail_date_passed),
            ),
        ofTarget = { resources.getString(R.string.goal_detail_of, it) },
        savedBefore = { resources.getString(R.string.goal_detail_saved_before, it) },
        archived = resources.getString(R.string.goal_detail_archived),
        contributions =
            ContributionWords(
                earlier = { resources.getString(R.string.goal_detail_earlier, it) },
                empty = resources.getString(R.string.goal_detail_empty),
                day = { date, today -> (if (date.year == today.year) shortDay else day).format(date) },
            ),
    )
}

/** The goal detail's words in the current locale, rebuilt when the resources change. */
@Composable
internal fun rememberGoalDetailWords(): GoalDetailWords {
    val resources = LocalContext.current.resources
    return remember(resources) { goalDetailWords(resources) }
}
