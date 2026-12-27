package dev.imagh.pft.app.ui.goals

import android.content.res.Resources
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import dev.imagh.pft.R
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private const val MONTH_SKELETON = "yMMM"

/**
 * The words of the Goals screen's rows and subtitle, already in the current locale, so [GoalRowMapper] stays a pure
 * function of data (the split `LoanTexts` makes). Amounts arrive formatted by `PaiseFormat`.
 *
 * @property row the fragments of a row.
 * @property meter what a screen reader says of a row's meter.
 * @property activeCount the screen's subtitle, "4 active", from the number of active goals.
 * @property noneYet the subtitle when there are no goals at all, active or archived.
 */
internal class GoalTexts(
    val row: GoalRowWords,
    val meter: GoalMeterWords,
    val activeCount: (Int) -> String,
    val noneYet: String,
)

/**
 * The fragments of a goal row.
 *
 * @property savedOf "₹10,000.00 of ₹1,00,000.00", from the two formatted amounts.
 * @property by "by Mar 2027", the month of the target date, in the phone's order.
 * @property percent "10%", the figure at the end of the title's line.
 * @property unverified "₹4,000.00 unverified", the line under the meter.
 * @property reached the pill of a goal whose target is met. A word, so it is never colour alone.
 */
internal class GoalRowWords(
    val savedOf: (saved: String, target: String) -> String,
    val by: (LocalDate) -> String,
    val percent: (Int) -> String,
    val unverified: (amount: String) -> String,
    val reached: String,
)

/**
 * What a screen reader says of a goal's meter. Neither repeats anything the row's text says (no percentage, no
 * amount), so the row reads each thing once (GD13).
 *
 * @property plain a meter with only a solid fill.
 * @property withUnverified a meter with a hatched part, which it names in words (B-3).
 */
internal class GoalMeterWords(
    val plain: String,
    val withUnverified: String,
)

/**
 * The goal words, built over [resources]. A function over plain arguments (the screen's composable passes the
 * current ones and remembers the result), so a test builds the real words without Compose.
 */
internal fun goalTexts(resources: Resources): GoalTexts {
    val month = goalDateFormatter(resources, MONTH_SKELETON)
    return GoalTexts(
        row =
            GoalRowWords(
                savedOf = { saved, target -> resources.getString(R.string.goals_saved_of, saved, target) },
                by = { resources.getString(R.string.goals_by, month.format(it)) },
                percent = { resources.getString(R.string.goals_percent, it) },
                unverified = { resources.getString(R.string.goals_unverified, it) },
                reached = resources.getString(R.string.goals_reached),
            ),
        meter =
            GoalMeterWords(
                plain = resources.getString(R.string.goals_meter_label),
                withUnverified = resources.getString(R.string.goals_meter_unverified_label),
            ),
        activeCount = { resources.getString(R.string.goals_active_count, it) },
        noneYet = resources.getString(R.string.goals_none_yet),
    )
}

/** A date written as [skeleton] in the phone's locale and order, for the goal screens' words. */
internal fun goalDateFormatter(
    resources: Resources,
    skeleton: String,
): DateTimeFormatter {
    val locale = resources.configuration.locales[0]
    return DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale)
}

/** The goal words in the current locale, rebuilt when the resources change. [goalTexts] does the work. */
@Composable
internal fun rememberGoalTexts(): GoalTexts {
    val resources = LocalContext.current.resources
    return remember(resources) { goalTexts(resources) }
}
