package dev.imagh.pft.app.ui.transactions

import dev.imagh.pft.app.ui.common.FieldCheck
import dev.imagh.pft.app.ui.common.FieldError
import dev.imagh.pft.app.ui.common.FieldState
import dev.imagh.pft.app.ui.common.SaveOutcome
import dev.imagh.pft.app.ui.common.checkAmount
import dev.imagh.pft.app.ui.common.positive
import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.transaction.LedgerTransaction
import dev.imagh.pft.ledger.transaction.LineDraft
import dev.imagh.pft.ledger.transaction.TransactionDraft
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.TransferDraft
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.ledger.validation.LedgerLimits
import dev.imagh.pft.ledger.validation.Validation
import dev.imagh.pft.money.Paise
import dev.imagh.pft.money.PaiseFormat
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** The rupee sign [PaiseFormat] puts first; the form shows it as a prefix, not as text. */
internal const val RUPEE_SIGN = "₹"

/**
 * The values of a form that passed every check, ready to become a draft.
 *
 * @property lines the checked items of a split form, or null for a plain one (its one item is built from the form).
 */
internal class Checked(
    val amount: Paise,
    val account: AccountId,
    val toAccount: AccountId?,
    val title: String?,
    val description: String?,
    val bankRef: String?,
    val lines: List<LineDraft>? = null,
)

/** What validation found: the form to show afterwards (with every error) and the values if all were valid. */
internal class Verdict(
    val form: TransactionEditUiState,
    val values: Checked?,
)

/** This form after a save that failed: no longer saving, with the fixed failure message to show. */
internal fun TransactionEditUiState.failedSave(): TransactionEditUiState = copy(saving = false, saveFailed = true)

/**
 * This form once its save ended as [outcome] (the failure has been logged by now). An edited transaction that
 * vanished is a stale screen (not found, nothing logged); a reference that vanished while creating is something the
 * user can redo, so it reads as a failed save, also with nothing logged.
 */
internal fun TransactionEditUiState.after(outcome: SaveOutcome): TransactionEditUiState =
    when (outcome) {
        SaveOutcome.SAVED -> copy(saving = false, saved = true)
        SaveOutcome.VANISHED -> if (editing) copy(saving = false, notFound = true) else failedSave()
        SaveOutcome.FAILED -> failedSave()
    }

/** This form after core refused the budgets it chose: no longer saving, with the fixed budget message to show. */
internal fun TransactionEditUiState.budgetRefusal(): TransactionEditUiState = copy(saving = false, budgetRefused = true)

/** True while the form cannot take a Save: not loaded, saving, saved, or its transaction was not found. */
internal val TransactionEditUiState.blocked: Boolean get() = !loaded || saving || saved || notFound

/**
 * Every field of this form checked with core's rules (the shared amount rule, then positive; the optional-name
 * rule with each text's limit; an account chosen; a transfer's destination chosen and different), with every
 * error set at once. A transfer's bank reference is not used, so it is not checked. A split form's items are
 * checked too (see [checked]), and it has no values to save until they add up to the amount exactly: the Save
 * button is disabled then, and a Save that arrives anyway writes nothing.
 */
internal fun TransactionEditUiState.validated(): Verdict {
    val transfer = type == TransactionType.TRANSFER
    val paise = amount.checkAmount().positive()
    val titleCheck = title.check { Validation.requireOptionalName(it, LedgerLimits.MAX_TITLE_LENGTH) }
    val noteCheck = description.check { Validation.requireOptionalName(it, LedgerLimits.MAX_DESCRIPTION_LENGTH) }
    val refCheck =
        if (transfer) {
            FieldCheck(null, bankRef)
        } else {
            bankRef.check { Validation.requireOptionalName(it, LedgerLimits.MAX_BANK_REF_LENGTH) }
        }
    val toError = if (transfer) toAccountError() else null
    val itemsVerdict = if (itemised) items.checked() else null
    val shown =
        copy(
            items = itemsVerdict?.items ?: items,
            amount = paise.state,
            title = titleCheck.state,
            description = noteCheck.state,
            bankRef = refCheck.state,
            accountError = if (accountId == null) FieldError.Required else null,
            toAccountError = toError,
        )
    // A null value is "no text" for an optional field, so its validity is read from its error.
    val textsValid = listOf(titleCheck.state, noteCheck.state, refCheck.state).all { it.error == null }
    val chosen = accountId
    val money = paise.value
    val itemsReady = itemsVerdict == null || (itemsVerdict.lines != null && !itemsUnbalanced)
    val ready = textsValid && toError == null && itemsReady
    val values =
        if (ready && money != null && chosen != null) {
            Checked(money, chosen, toAccountId, titleCheck.value, noteCheck.value, refCheck.value, itemsVerdict?.lines)
        } else {
            null
        }
    return Verdict(shown, values)
}

private fun TransactionEditUiState.toAccountError(): FieldError? =
    when (toAccountId) {
        null -> FieldError.Required
        accountId -> FieldError.SameAccount
        else -> null
    }

/**
 * When the entry happened: [stored]'s instant if [date] is still its day in [zone] (kept to the millisecond, so a
 * clock-change overlap cannot shift it), else [date] at [timeOfDay].
 */
internal fun occurredAt(
    date: LocalDate,
    stored: StoredTransaction?,
    zone: ZoneId,
    timeOfDay: LocalTime,
): Instant {
    val was = stored?.transaction?.occurredAt
    return if (was != null && date == was.atZone(zone).toLocalDate()) {
        was
    } else {
        ZonedDateTime.of(date, timeOfDay, zone).toInstant()
    }
}

/**
 * What this form saves, from the [values] that passed [validated] and the instant [at]. A transfer carries the
 * tags only; an expense or income has the split form's items, or one item with the category, tags, and the stored
 * item's id and note (kept, so an edit audits only what changed). An expense or income also carries the budgets
 * it is assigned to: always the whole set (an empty one clears it), never null.
 */
internal fun TransactionEditUiState.draftFor(
    values: Checked,
    at: Instant,
): EditDraft =
    if (type == TransactionType.TRANSFER) {
        EditDraft.Move(
            TransferDraft(
                values.account,
                checkNotNull(values.toAccount),
                values.amount,
                at,
                values.title,
                values.description,
                tagIds,
            ),
        )
    } else {
        EditDraft.Plain(
            TransactionDraft(
                type = type,
                amount = values.amount,
                occurredAt = at,
                accountId = values.account,
                title = values.title,
                description = values.description,
                bankRef = values.bankRef,
                lines = values.lines ?: listOf(LineDraft(lineId, values.amount, categoryId, tagIds, lineNote)),
                // Always the whole set, never null: the form shows what is stored, so an edit changes only what the
                // user changed. A type other than expense has cleared it (core refuses a non-empty set there).
                budgetIds = budgetIds,
            ),
        )
    }

/**
 * This form filled from the [stored] transaction, its date read in [zone]: a plain one fills the category, tags,
 * id and note of its one item; an itemised one (not a transfer) fills [TransactionEditUiState.items].
 */
internal fun TransactionEditUiState.filledFrom(
    stored: StoredTransaction,
    zone: ZoneId,
): TransactionEditUiState {
    val txn = stored.transaction
    val transfer = txn.type == TransactionType.TRANSFER
    val single = stored.lines.singleOrNull()
    return copy(
        type = txn.type,
        typeOptions = txn.typeOptions(),
        amount = FieldState(PaiseFormat.format(txn.amount).removePrefix(RUPEE_SIGN)),
        accountId = txn.accountId,
        toAccountId = stored.toAccountId,
        date = txn.occurredAt.atZone(zone).toLocalDate(),
        title = FieldState(txn.title.orEmpty()),
        description = FieldState(txn.description.orEmpty()),
        bankRef = FieldState(txn.bankRef.orEmpty()),
        categoryId = single?.categoryId,
        budgetIds = txn.budgetIds,
        tagIds = single?.tagIds.orEmpty(),
        lineId = single?.meta?.id,
        lineNote = single?.note,
        items = if (single == null) stored.lines.mapIndexed(::storedItem) else emptyList(),
        nextItemKey = if (single == null) stored.lines.size else 0,
    )
}

/**
 * The types an edit of this stored transaction may switch between: none for a transfer (it never becomes anything
 * else); expense only for an EMI of a loan or a purchase converted into one (core refuses to turn either into an
 * income, `LoanLinked`, so the form does not offer it: the user unlinks it first); expense and income otherwise.
 * A single type is no choice, so the form draws no type selector for it.
 */
private fun LedgerTransaction.typeOptions(): List<TransactionType> =
    when {
        type == TransactionType.TRANSFER -> emptyList()
        loanId != null || neutralisedByLoanId != null -> listOf(TransactionType.EXPENSE)
        else -> listOf(TransactionType.EXPENSE, TransactionType.INCOME)
    }

/**
 * True when the form draws the "Budgets" field (plan BD16): an expense only, and only when there is something to
 * show: a budget on offer for the date, or a budget already chosen that can be named (so it can be removed).
 * Income and transfer never show it, and a form with no MANUAL budget does not grow a field it cannot use.
 */
internal val TransactionEditUiState.budgetsShown: Boolean
    get() =
        type == TransactionType.EXPENSE &&
            (offeredBudgets.isNotEmpty() || budgetIds.any { it in names.budgets })

/**
 * True when this save refusal is about the budgets the form chose, which the form answers itself with a fixed
 * message: an assignment core cannot take (`NotAssignable`), or a budget that is missing, deleted or archived.
 * The record kind is checked, so a missing *transaction*, account or category stays what it was (a stale screen
 * or a failed save), and nothing but the kind is looked at (never a name).
 */
internal fun LedgerError.refusesBudgets(): Boolean =
    when (this) {
        is LedgerError.NotAssignable -> true
        is LedgerError.NotFound -> what == BUDGET_KIND
        is LedgerError.Deleted -> what == BUDGET_KIND
        is LedgerError.Archived -> what == BUDGET_KIND
        else -> false
    }

/** The record kind core's errors name for a budget (`BudgetAssignmentCheck`). */
private const val BUDGET_KIND = "budget"
