package dev.imagh.pft.app.ui.recurring

import dev.imagh.pft.app.ui.common.FieldCheck
import dev.imagh.pft.app.ui.common.FieldError
import dev.imagh.pft.app.ui.common.FieldState
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.recurring.RecurringLimits
import dev.imagh.pft.recurring.RuleKind
import dev.imagh.pft.recurring.schedule.RecurrenceSchedule

/** How many years after the first date "Ends on" opens when it is chosen: a visible default the user can change. */
private const val END_DATE_YEARS = 1L

/** The kinds of record a refusal names (core's `RecurringTemplateCheck` uses the same words; they are never a name). */
private const val ACCOUNT = "account"
private const val CATEGORY = "category"
private const val TAG = "tag"

/**
 * This state after [change] (plan ED17). Every change clears the save-failed message. A change to a field that is
 * fixed once a rule exists (kind, type, "Every", its unit and the first date) does nothing while
 * [RecurringEditUiState.editing] (plan §12 Q1), and the destination and category changes do nothing where the
 * type has none.
 */
internal fun RecurringEditUiState.after(change: RecurringEditChange): RecurringEditUiState {
    val next =
        when (change) {
            is RecurringEditChange.Kind,
            is RecurringEditChange.Type,
            is RecurringEditChange.Every,
            is RecurringEditChange.EveryUnit,
            is RecurringEditChange.Starts,
            -> if (editing) this else afterFixedField(change)
            is RecurringEditChange.Ends,
            is RecurringEditChange.EndsOn,
            is RecurringEditChange.Count,
            -> afterEndsChange(change)
            else -> afterRuleField(change)
        }
    return next.copy(saveFailed = false)
}

/** [change] to a field that is fixed once a rule exists; only reached when creating. */
private fun RecurringEditUiState.afterFixedField(change: RecurringEditChange): RecurringEditUiState =
    when (change) {
        // A subscription is an expense: choosing it drops what only another type has.
        is RecurringEditChange.Kind ->
            when (change.kind) {
                RuleKind.SUBSCRIPTION -> copy(kind = change.kind).withType(TransactionType.EXPENSE)
                RuleKind.RECURRING -> copy(kind = change.kind)
                // Unreachable: the form offers RECURRING and SUBSCRIPTION only, and an EMI rule is managed from its
                // loan (core refuses it with ManagedByLoan). Ignored rather than adopted, so a stray change cannot
                // turn a new rule into an EMI without a loan.
                RuleKind.EMI -> this
            }
        is RecurringEditChange.Type -> if (isSubscription) this else withType(change.type)
        is RecurringEditChange.Every -> copy(every = every.edit(change.text))
        is RecurringEditChange.EveryUnit -> copy(frequency = change.frequency)
        is RecurringEditChange.Starts -> copy(startsOn = change.date, startsError = null, endsError = null)
        else -> this
    }

/**
 * The state with [chosen] as its type. A different type drops the category (it belongs to the old type's kind, or
 * a transfer has none) and the destination (only a transfer has one), so switching to a transfer and back leaves
 * no stale destination.
 */
private fun RecurringEditUiState.withType(chosen: TransactionType): RecurringEditUiState =
    if (type == chosen) {
        this
    } else {
        copy(
            type = chosen,
            categoryId = null,
            categoryError = null,
            toAccountId = null,
            toAccountError = null,
        )
    }

/** [change] to how the rule ends; a field is changed only while its end is the one chosen. */
private fun RecurringEditUiState.afterEndsChange(change: RecurringEditChange): RecurringEditUiState =
    when (change) {
        is RecurringEditChange.Ends -> withEnds(change.ends)
        is RecurringEditChange.EndsOn ->
            if (ends == RecurringEnds.ON_DATE) copy(endsOn = change.date, endsError = null) else this
        is RecurringEditChange.Count ->
            if (ends == RecurringEnds.AFTER_COUNT) copy(count = count.edit(change.text)) else this
        else -> this
    }

/**
 * The state with [chosen] as its end. "Ends on" opens a year after the first date and every field of an end that is
 * not chosen is dropped, so a rule that never ends carries neither a date nor a count (core refuses both set).
 */
private fun RecurringEditUiState.withEnds(chosen: RecurringEnds): RecurringEditUiState =
    copy(
        ends = chosen,
        endsOn = if (chosen == RecurringEnds.ON_DATE) endsOn ?: startsOn?.plusYears(END_DATE_YEARS) else null,
        endsError = null,
        count = if (chosen == RecurringEnds.AFTER_COUNT) count else FieldState(),
    )

/** [change] to a field that is editable on every rule. */
private fun RecurringEditUiState.afterRuleField(change: RecurringEditChange): RecurringEditUiState =
    when (change) {
        is RecurringEditChange.Name -> copy(name = name.edit(change.text))
        is RecurringEditChange.Amount -> copy(amount = amount.edit(change.text))
        is RecurringEditChange.Account -> copy(accountId = change.id, accountError = null)
        is RecurringEditChange.ToAccount ->
            if (isTransfer) copy(toAccountId = change.id, toAccountError = null) else this
        is RecurringEditChange.Category ->
            if (isTransfer) this else copy(categoryId = change.id, categoryError = null)
        is RecurringEditChange.Tags -> copy(tagIds = change.ids, tagsError = null)
        is RecurringEditChange.Mode -> copy(mode = change.mode)
        else -> this
    }

/**
 * Checks this field's text as a whole number in [range], written in ASCII digits.
 *
 * The text is trimmed and read character by character (`'0'..'9'`, never `isDigit`, which also takes Arabic-Indic
 * and full-width digits), and `toIntOrNull` refuses what overflows, so no hidden character survives. Core checks
 * the schedule again.
 *
 * @return the number and this state with no error; or a null value and [FieldError.Required] (blank) or
 *   [FieldError.OutOfRange] (anything else). The text is never altered.
 */
internal fun FieldState.checkWholeNumber(range: IntRange): FieldCheck<Int> {
    val trimmed = text.trim()
    val number = trimmed.takeIf { it.all { char -> char in '0'..'9' } }?.toIntOrNull()
    return when {
        trimmed.isEmpty() -> FieldCheck(null, copy(error = FieldError.Required))
        number == null || number !in range ->
            FieldCheck(null, copy(error = FieldError.OutOfRange(range.first, range.last)))
        else -> FieldCheck(number, copy(error = null))
    }
}

/** The "Every" numbers the form takes: 1 to core's [RecurringLimits.MAX_EVERY]. */
internal val EVERY_RANGE: IntRange = 1..RecurringLimits.MAX_EVERY

/** The counts the form takes for "After a number of times": 1 to core's [RecurringLimits.MAX_COUNT]. */
internal val COUNT_RANGE: IntRange = 1..RecurringLimits.MAX_COUNT

/**
 * The schedule this form describes, or null while it is not one (not loaded, a bad "Every", an end that is not
 * valid): what the preview is worked out from. Applies core's own check, so it never yields a schedule core would
 * refuse.
 */
internal fun RecurringEditUiState.scheduleOrNull(): RecurrenceSchedule? {
    val start = startsOn
    val step = every.checkWholeNumber(EVERY_RANGE).value
    val dated = ends == RecurringEnds.ON_DATE
    val counted = ends == RecurringEnds.AFTER_COUNT
    val end = endsOn.takeIf { dated }
    val times = count.checkWholeNumber(COUNT_RANGE).value.takeIf { counted }
    // A chosen end that has no value yet (no date, or a count that is not a number) is not a schedule.
    val endMissing = (dated && end == null) || (counted && times == null)
    return if (start == null || step == null || endMissing) {
        null
    } else {
        try {
            RecurrenceSchedule(frequency, step, start, end, times).validated()
        } catch (_: LedgerError.InvalidRange) {
            // An end before the start, or a date out of core's years: no schedule, so no preview.
            null
        }
    }
}

/**
 * This state after core refused the save with [rule], when the refusal is about one field, or null when it is not
 * one the form shows itself (the caller then treats it as a vanished rule or an unexpected failure).
 *
 * - [LedgerError.SameAccount] is on To account.
 * - An account, category or tag that is archived, deleted or gone since the form opened is on its own field.
 *   Core names the kind of record but not which account, so a transfer marks both of its accounts.
 * - [LedgerError.InvalidRange] on a new rule is the first date (the form checks everything else about the
 *   schedule itself): it is more than [RecurringLimits.MAX_PAST_START_DAYS] days ago.
 *
 * The state is no longer saving. Nothing is logged: these are answers, not failures.
 */
internal fun RecurringEditUiState.refusedBy(rule: LedgerError): RecurringEditUiState? =
    when (rule) {
        is LedgerError.SameAccount -> copy(toAccountError = FieldError.SameAccount)
        is LedgerError.InvalidRange ->
            if (editing) null else copy(startsError = FieldError.StartTooOld(RecurringLimits.MAX_PAST_START_DAYS))
        is LedgerError.NotFound -> unavailable(rule.what)
        is LedgerError.Deleted -> unavailable(rule.what)
        is LedgerError.Archived -> unavailable(rule.what)
        else -> null
    }?.copy(saving = false)

/** This state with the field for the kind of record [what] marked unavailable, or null for any other record. */
private fun RecurringEditUiState.unavailable(what: String): RecurringEditUiState? =
    when (what) {
        ACCOUNT ->
            copy(
                accountError = FieldError.Unavailable,
                toAccountError = if (isTransfer) FieldError.Unavailable else toAccountError,
            )
        CATEGORY -> copy(categoryError = FieldError.Unavailable)
        TAG -> copy(tagsError = FieldError.Unavailable)
        else -> null
    }
