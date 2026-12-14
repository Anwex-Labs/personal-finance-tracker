package dev.imagh.pft.app.ui.recurring

import dev.imagh.pft.app.ui.common.MomentWords
import dev.imagh.pft.recurring.RuleMode
import java.time.LocalDate

/**
 * The titles of a recurring rule's history entries.
 *
 * @property created the rule was created.
 * @property edited a field changed.
 * @property deleted the rule was deleted.
 * @property restored the rule was brought back.
 * @property status the titles of a change of status.
 */
internal class RecurringHistoryTitles(
    val created: String,
    val edited: String,
    val deleted: String,
    val restored: String,
    val status: RecurringHistoryStatusTitles,
)

/**
 * The titles of a rule's change of status.
 *
 * @property paused the rule was put on hold.
 * @property cancelled the rule was stopped.
 * @property resumed the rule was made active again (no date was skipped by the resume).
 * @property resumedSkipping a resume that recorded the given number of dates inside the pause as skipped
 *   ("Resumed · 2 dates skipped"); the number is always at least one.
 */
internal class RecurringHistoryStatusTitles(
    val paused: String,
    val cancelled: String,
    val resumed: String,
    val resumedSkipping: (Int) -> String,
)

/**
 * The labels of the fields a rule's history line names.
 *
 * @property name the rule's name.
 * @property amount what each generated transaction is for.
 * @property account the account the money leaves or arrives in.
 * @property toAccount a transfer's destination.
 * @property category the generated item's category.
 * @property other the labels of the remaining fields.
 */
internal class RecurringHistoryLabels(
    val name: String,
    val amount: String,
    val account: String,
    val toAccount: String,
    val category: String,
    val other: RecurringHistoryOtherLabels,
)

/**
 * The labels of the rest of a rule's fields.
 *
 * @property tags the generated item's tags.
 * @property endsOn the last day a date may fall on.
 * @property dateCount how many dates there are in all.
 * @property mode what happens when a date falls due (added automatically, or ask first).
 * @property status where the rule is in its life.
 */
internal class RecurringHistoryOtherLabels(
    val tags: String,
    val endsOn: String,
    val dateCount: String,
    val mode: String,
    val status: String,
)

/**
 * How a stored value reads.
 *
 * @property unknown the text of an id, an amount, a number, a date or a word that cannot be read, so no raw value
 *   is ever shown.
 * @property none the text of a field that is not set.
 * @property day a due date as a history entry's title writes it ("1 Dec").
 * @property date a date with its year, for an end date ("1 Dec 2027").
 * @property mode the word for a rule's mode.
 */
internal class RecurringHistoryValues(
    val unknown: String,
    val none: String,
    val day: (LocalDate) -> String,
    val date: (LocalDate) -> String,
    val mode: (RuleMode) -> String,
)

/**
 * What became of a date, as the second half of its entry ("1 Dec: added automatically").
 *
 * @property addedAutomatically the engine added the transaction by itself.
 * @property confirmed the user confirmed the date and the transaction was added.
 * @property skipped the date was skipped, by the user or by a resume.
 * @property waiting the date is waiting for the user.
 */
internal class RecurringHistoryOutcomes(
    val addedAutomatically: String,
    val confirmed: String,
    val skipped: String,
    val waiting: String,
)

/**
 * How a line is phrased.
 *
 * @property change a changed field: the label, the old value and the new one ("Amount ₹649.00 → ₹699.00").
 * @property fact a field with a value and no old one ("Name Netflix"), for a rule that was created.
 * @property dated a date and what became of it: the formatted day and the outcome ("1 Dec: skipped").
 */
internal class RecurringHistoryPhrases(
    val change: (String, String, String) -> String,
    val fact: (String, String) -> String,
    val dated: (String, String) -> String,
)

/**
 * The words and formats a recurring rule's history needs, already translated by the screen, so
 * [RecurringHistoryMapper] stays a pure function and a test needs no resources (the same split as
 * `BudgetHistoryTexts`).
 *
 * @property titles the entries' titles.
 * @property labels the field labels.
 * @property values how a value reads.
 * @property outcomes what became of a date.
 * @property phrases how a line is phrased.
 * @property moment how a moment and a person read, shared with the other histories.
 */
internal class RecurringHistoryTexts(
    val titles: RecurringHistoryTitles,
    val labels: RecurringHistoryLabels,
    val values: RecurringHistoryValues,
    val outcomes: RecurringHistoryOutcomes,
    val phrases: RecurringHistoryPhrases,
    val moment: MomentWords,
)
