package dev.imagh.pft.app.ui.goals

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import dev.imagh.pft.R
import dev.imagh.pft.app.ui.common.MomentWords
import java.time.LocalDate

private const val DAY_SKELETON = "yMMMd"

/**
 * The titles of a goal's history entries.
 *
 * @property created the goal was added.
 * @property edited a field changed.
 * @property archived it was archived.
 * @property unarchived it was made active again.
 * @property deleted it was deleted.
 * @property restored it was brought back.
 */
internal class GoalHistoryTitles(
    val created: String,
    val edited: String,
    val archived: String,
    val unarchived: String,
    val deleted: String,
    val restored: String,
)

/**
 * The labels of the fields a goal history line names.
 *
 * @property name what the user calls the goal.
 * @property target the amount to be saved.
 * @property targetDate the day to have saved it by.
 * @property saved the amount set aside before tracking began.
 */
internal class GoalHistoryLabels(
    val name: String,
    val target: String,
    val targetDate: String,
    val saved: String,
)

/**
 * How a stored value reads.
 *
 * @property unknown the text of an amount, a day or a name that cannot be read, so no raw value is ever shown.
 * @property none the text of a target date that was not set (the old side of a date being added).
 * @property day a day with its year, as the locale writes it.
 */
internal class GoalHistoryValues(
    val unknown: String,
    val none: String,
    val day: (LocalDate) -> String,
)

/**
 * How a line is phrased.
 *
 * @property change a changed field: the label, the old value and the new one ("Target ₹1,00,000.00 → ₹1,50,000.00").
 * @property fact a field with a value and no old one ("Target ₹1,00,000.00"), for a goal that was added.
 * @property removed a field that was cleared, given its label ("Target date removed").
 */
internal class GoalHistoryPhrases(
    val change: (String, String, String) -> String,
    val fact: (String, String) -> String,
    val removed: (String) -> String,
)

/**
 * The words and formats a goal's history needs, already translated, so [GoalHistoryMapper] stays a pure function and
 * a test needs no resources (the same split as `LoanHistoryTexts`).
 *
 * @property titles the entries' titles.
 * @property labels the field labels.
 * @property values how a value reads.
 * @property phrases how a line is phrased.
 * @property moment how a moment and a person read, shared with the other histories.
 */
internal class GoalHistoryTexts(
    val titles: GoalHistoryTitles,
    val labels: GoalHistoryLabels,
    val values: GoalHistoryValues,
    val phrases: GoalHistoryPhrases,
    val moment: MomentWords,
)

/**
 * The goal history's words in the current locale, rebuilt when it changes; moments use [moment] (the transaction
 * history's, in the user's zone).
 */
@Composable
internal fun rememberGoalHistoryTexts(moment: MomentWords): GoalHistoryTexts {
    val resources = LocalContext.current.resources
    // Read so a locale change rebuilds the words.
    val configuration = LocalConfiguration.current
    return remember(resources, configuration, moment) { goalHistoryTexts(resources, moment) }
}

/**
 * The goal history's words over [resources], with moments from [moment] (the transaction history's, in the user's
 * zone). A plain function, so a test builds the real words without Compose.
 */
internal fun goalHistoryTexts(
    resources: Resources,
    moment: MomentWords,
): GoalHistoryTexts {
    val day = goalDateFormatter(resources, DAY_SKELETON)
    return GoalHistoryTexts(
        titles =
            GoalHistoryTitles(
                created = resources.getString(R.string.history_created),
                edited = resources.getString(R.string.history_edited),
                archived = resources.getString(R.string.goal_history_archived),
                unarchived = resources.getString(R.string.goal_history_unarchived),
                deleted = resources.getString(R.string.history_deleted),
                restored = resources.getString(R.string.history_restored),
            ),
        labels =
            GoalHistoryLabels(
                name = resources.getString(R.string.goal_name_label),
                target = resources.getString(R.string.goal_history_target),
                targetDate = resources.getString(R.string.goal_history_target_date),
                saved = resources.getString(R.string.goal_history_saved),
            ),
        values =
            GoalHistoryValues(
                unknown = resources.getString(R.string.history_unknown),
                none = resources.getString(R.string.history_none),
                day = day::format,
            ),
        phrases =
            GoalHistoryPhrases(
                change = { label, from, to -> resources.getString(R.string.history_change, label, from, to) },
                fact = { label, value -> resources.getString(R.string.history_fact, label, value) },
                removed = { resources.getString(R.string.history_item_removed, it) },
            ),
        moment = moment,
    )
}
