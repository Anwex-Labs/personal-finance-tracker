package dev.imagh.pft.app.ui.recurring

import android.content.res.Resources
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import dev.imagh.pft.R
import dev.imagh.pft.recurring.ProblemState
import dev.imagh.pft.recurring.RuleKind
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.TemplateRecord
import dev.imagh.pft.recurring.schedule.Frequency
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The words of the Recurring screen, already in the current locale, so [RecurringRowMapper] stays a pure function
 * of data (the split `BudgetTexts` makes). Amounts never go through here: they are drawn by `MoneyText`, as
 * magnitudes with the sign of their type.
 *
 * @property schedule the schedule fragments of a row's lines.
 * @property status the chips and badges. Each is a word, so a status is never colour alone.
 * @property sheet the reason a confirm sheet gives for a date that cannot be added.
 * @property activeCount the screen's subtitle, "3 active", from the number of active rules.
 */
internal class RecurringTexts(
    val schedule: ScheduleWords,
    val status: StatusWords,
    val sheet: SheetWords,
    val activeCount: (Int) -> String,
)

/**
 * The fragments of a row's second line.
 *
 * @property every "Every month" / "Every 2 weeks": a plural of the frequency, from how many of them.
 * @property date a date as the screen writes it ("1 Dec", with the year when it is not this year), from the date
 *   and today.
 * @property due "Due 1 Dec", from a formatted date.
 * @property next "next 1 Jan", from a formatted date.
 * @property noMoreDates what an active rule past its end date or count says in place of a next date.
 * @property mode what a rule says of its mode: "adds automatically" or "asks you".
 */
internal class ScheduleWords(
    val every: (frequency: Frequency, count: Int) -> String,
    val date: (date: LocalDate, today: LocalDate) -> String,
    val due: (String) -> String,
    val next: (String) -> String,
    val noMoreDates: String,
    val mode: (RuleMode) -> String,
)

/**
 * The status words of a row.
 *
 * @property overdue the chip of a waiting date before today.
 * @property today the chip of a waiting date due today.
 * @property kind the badge of a rule's kind ("Subscription", "EMI"), or null for a plain repeating rule.
 * @property pausedSince "Paused since 3 Nov", from a formatted date.
 * @property cancelled the chip of a cancelled rule.
 * @property couldntAdd what a waiting automatic date says of itself: the ledger refused to add it.
 */
internal class StatusWords(
    val overdue: String,
    val today: String,
    val kind: (RuleKind) -> String?,
    val pausedSince: (String) -> String,
    val cancelled: String,
    val couldntAdd: String,
)

/**
 * The words of the confirm sheet's reason for a date that cannot be added.
 *
 * @property couldntAddBecause "Couldn't add automatically: ...", from the reasons already worded.
 * @property record which of the rule's references is unusable ("the account").
 * @property state what is wrong with it ("is archived").
 */
internal class SheetWords(
    val couldntAddBecause: (String) -> String,
    val record: (TemplateRecord) -> String,
    val state: (ProblemState) -> String,
)

/**
 * The recurring words for [locale], built over [resources]. A function over plain arguments (the screen's
 * composable passes the current ones and remembers the result), so a test builds the real words without Compose.
 */
internal fun recurringTexts(
    resources: Resources,
    locale: Locale,
): RecurringTexts {
    val withYear = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "dMMMy"), locale)
    val withoutYear = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "dMMM"), locale)
    return RecurringTexts(
        schedule =
            ScheduleWords(
                every = { frequency, count ->
                    resources.getQuantityString(everyPlural(frequency), count, count)
                },
                date = { date, today -> (if (date.year == today.year) withoutYear else withYear).format(date) },
                due = { resources.getString(R.string.recurring_due, it) },
                next = { resources.getString(R.string.recurring_next, it) },
                noMoreDates = resources.getString(R.string.recurring_no_more_dates),
                mode = { resources.getString(modeString(it)) },
            ),
        status =
            StatusWords(
                overdue = resources.getString(R.string.recurring_chip_overdue),
                today = resources.getString(R.string.recurring_chip_today),
                kind = {
                    when (it) {
                        RuleKind.SUBSCRIPTION -> resources.getString(R.string.recurring_subscription)
                        RuleKind.EMI -> resources.getString(R.string.recurring_kind_emi)
                        RuleKind.RECURRING -> null
                    }
                },
                pausedSince = { resources.getString(R.string.recurring_paused_since, it) },
                cancelled = resources.getString(R.string.recurring_cancelled),
                couldntAdd = resources.getString(R.string.recurring_couldnt_add),
            ),
        sheet =
            SheetWords(
                couldntAddBecause = { resources.getString(R.string.recurring_couldnt_add_because, it) },
                record = { resources.getString(recordString(it)) },
                state = { resources.getString(stateString(it)) },
            ),
        activeCount = { resources.getString(R.string.recurring_active_count, it) },
    )
}

private fun everyPlural(frequency: Frequency): Int =
    when (frequency) {
        Frequency.DAILY -> R.plurals.recurring_every_day
        Frequency.WEEKLY -> R.plurals.recurring_every_week
        Frequency.MONTHLY -> R.plurals.recurring_every_month
        Frequency.YEARLY -> R.plurals.recurring_every_year
    }

private fun modeString(mode: RuleMode): Int =
    when (mode) {
        RuleMode.AUTO -> R.string.recurring_adds_automatically
        RuleMode.CONFIRM -> R.string.recurring_asks_you
    }

private fun recordString(record: TemplateRecord): Int =
    when (record) {
        TemplateRecord.ACCOUNT -> R.string.recurring_record_account
        TemplateRecord.DESTINATION -> R.string.recurring_record_destination
        TemplateRecord.CATEGORY -> R.string.recurring_record_category
        TemplateRecord.TAG -> R.string.recurring_record_tag
    }

private fun stateString(state: ProblemState): Int =
    when (state) {
        ProblemState.ARCHIVED -> R.string.recurring_state_archived
        ProblemState.DELETED -> R.string.recurring_state_deleted
        ProblemState.MISSING -> R.string.recurring_state_missing
    }

/**
 * The recurring words in the current locale, rebuilt when the locale or the resources change (the screen and the
 * sheet share one). [recurringTexts] does the work, so a test builds the same words without Compose.
 */
@Composable
internal fun rememberRecurringTexts(): RecurringTexts {
    val resources = LocalContext.current.resources
    val locale = LocalConfiguration.current.locales[0]
    return remember(resources, locale) { recurringTexts(resources, locale) }
}
