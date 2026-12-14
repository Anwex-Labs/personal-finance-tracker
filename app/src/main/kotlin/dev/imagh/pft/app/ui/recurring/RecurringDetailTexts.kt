package dev.imagh.pft.app.ui.recurring

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import dev.imagh.pft.R
import dev.imagh.pft.recurring.ProblemState
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.TemplateRecord

/**
 * The words of the rule detail that [RecurringTexts] does not already have, already in the current locale, so
 * [RecurringDetailMapper] stays a pure function of data (the split `BudgetDetailTexts` makes). Dates and the
 * frequency come from [RecurringTexts.schedule]; amounts are drawn by `MoneyText`.
 *
 * @property status the status chips and the subtitle of a rule that is not active.
 * @property labels the facts' labels.
 * @property values the facts' values that are words, not data.
 * @property dates the Dates section's rows.
 * @property attention "Needs attention: account archived", in pieces.
 */
internal class RecurringDetailWords(
    val status: DetailStatusWords,
    val labels: FactLabels,
    val values: FactValues,
    val dates: DateWords,
    val attention: AttentionWords,
)

/**
 * The words that say where a rule stands.
 *
 * @property active the chip of an active rule.
 * @property paused the chip of a paused rule (the subtitle says since when).
 * @property cancelled the chip of a cancelled rule.
 * @property stoppedSince the subtitle of a cancelled rule, "Stopped since 3 Nov", from a formatted date: the day its
 *   dates stopped (a rule cancelled while paused keeps the day it was paused).
 */
internal class DetailStatusWords(
    val active: String,
    val paused: String,
    val cancelled: String,
    val stoppedSince: (String) -> String,
)

/**
 * The facts' labels.
 *
 * @property schedule the labels of the facts about the schedule.
 * @property accounts the account's label: "Account", or "From account" and "To account" for a transfer.
 */
internal class FactLabels(
    val schedule: ScheduleLabels,
    val accounts: AccountLabels,
    val category: String,
    val tags: String,
)

/** The labels of the schedule facts. */
internal class ScheduleLabels(
    val repeats: String,
    val firstDue: String,
    val ends: String,
    val whenDue: String,
)

/** The labels of the account facts: one for an expense or income, two for a transfer. */
internal class AccountLabels(
    val account: String,
    val from: String,
    val to: String,
)

/**
 * The facts' values that are words.
 *
 * @property never "Never" (a rule with no end).
 * @property endsOn "On 5 Mar 2027", from a formatted date.
 * @property endsAfter "After 12 times", from the count.
 * @property mode "Ask me first" or "Add automatically".
 * @property uncategorised a rule with no category.
 * @property unknown a reference that has no record (nothing to name).
 */
internal class FactValues(
    val never: String,
    val endsOn: (String) -> String,
    val endsAfter: (Int) -> String,
    val mode: (RuleMode) -> String,
    val uncategorised: String,
    val unknown: String,
)

/**
 * The Dates section's rows.
 *
 * @property nextDue "Next due 1 Jan", from a formatted date.
 * @property row "1 Dec · Added": a formatted date and one of the statuses.
 * @property added what became of a date that has its transaction.
 * @property addedThenDeleted a date whose transaction was deleted afterwards.
 * @property skipped a date the user (or a resume) declined.
 * @property waiting a date that waits for the user.
 */
internal class DateWords(
    val nextDue: (String) -> String,
    val row: (date: String, status: String) -> String,
    val added: String,
    val addedThenDeleted: String,
    val skipped: String,
    val waiting: String,
)

/**
 * The pieces of "Needs attention: account archived; tag deleted".
 *
 * @property needsAttention the whole line, from the reasons already worded and joined.
 * @property item one reason, "account archived", from a record word and a state word.
 * @property record the word for a reference.
 * @property state the word for what is wrong with it.
 */
internal class AttentionWords(
    val needsAttention: (String) -> String,
    val item: (record: String, state: String) -> String,
    val record: (TemplateRecord) -> String,
    val state: (ProblemState) -> String,
)

/** The rule detail's words over [resources]; a function over plain arguments, so a test builds them without Compose. */
internal fun recurringDetailWords(resources: Resources): RecurringDetailWords =
    RecurringDetailWords(
        status =
            DetailStatusWords(
                active = resources.getString(R.string.recurring_detail_active),
                paused = resources.getString(R.string.recurring_detail_paused),
                cancelled = resources.getString(R.string.recurring_cancelled),
                stoppedSince = { resources.getString(R.string.recurring_detail_stopped_since, it) },
            ),
        labels =
            FactLabels(
                schedule =
                    ScheduleLabels(
                        repeats = resources.getString(R.string.recurring_repeats_label),
                        firstDue = resources.getString(R.string.recurring_fact_first_due),
                        ends = resources.getString(R.string.recurring_ends_label),
                        whenDue = resources.getString(R.string.recurring_mode_label),
                    ),
                accounts =
                    AccountLabels(
                        account = resources.getString(R.string.transaction_account_label),
                        from = resources.getString(R.string.transaction_from_label),
                        to = resources.getString(R.string.transaction_to_label),
                    ),
                category = resources.getString(R.string.recurring_fact_category),
                tags = resources.getString(R.string.recurring_fact_tags),
            ),
        values =
            FactValues(
                never = resources.getString(R.string.recurring_ends_never),
                endsOn = { resources.getString(R.string.recurring_fact_ends_on, it) },
                endsAfter = { resources.getQuantityString(R.plurals.recurring_fact_ends_after, it, it) },
                mode = { resources.getString(modeLabel(it)) },
                uncategorised = resources.getString(R.string.transaction_uncategorised),
                unknown = resources.getString(R.string.recurring_fact_unknown),
            ),
        dates =
            DateWords(
                nextDue = { resources.getString(R.string.recurring_dates_next, it) },
                row = { date, status -> resources.getString(R.string.recurring_dates_row, date, status) },
                added = resources.getString(R.string.recurring_date_added),
                addedThenDeleted = resources.getString(R.string.recurring_date_added_deleted),
                skipped = resources.getString(R.string.recurring_date_skipped),
                waiting = resources.getString(R.string.recurring_date_waiting),
            ),
        attention =
            AttentionWords(
                needsAttention = { resources.getString(R.string.recurring_attention, it) },
                item = { record, state -> resources.getString(R.string.recurring_attention_item, record, state) },
                record = { resources.getString(attentionRecord(it)) },
                state = { resources.getString(attentionState(it)) },
            ),
    )

/** The string behind a rule mode's name ("Ask me first", "Add automatically"). */
internal fun modeLabel(mode: RuleMode): Int =
    when (mode) {
        RuleMode.CONFIRM -> R.string.recurring_mode_confirm
        RuleMode.AUTO -> R.string.recurring_mode_auto
    }

private fun attentionRecord(record: TemplateRecord): Int =
    when (record) {
        TemplateRecord.ACCOUNT -> R.string.recurring_attention_account
        TemplateRecord.DESTINATION -> R.string.recurring_attention_destination
        TemplateRecord.CATEGORY -> R.string.recurring_attention_category
        TemplateRecord.TAG -> R.string.recurring_attention_tag
    }

private fun attentionState(state: ProblemState): Int =
    when (state) {
        ProblemState.ARCHIVED -> R.string.recurring_attention_archived
        ProblemState.DELETED -> R.string.recurring_attention_deleted
        ProblemState.MISSING -> R.string.recurring_attention_missing
    }

/** The rule detail's words in the current locale, rebuilt when the locale or the resources change. */
@Composable
internal fun rememberRecurringDetailWords(): RecurringDetailWords {
    val resources = LocalContext.current.resources
    val locale = LocalConfiguration.current.locales[0]
    return remember(resources, locale) { recurringDetailWords(resources) }
}
