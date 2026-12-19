package dev.imagh.pft.app.ui.loans

import dev.imagh.pft.app.ui.common.DigitsText
import dev.imagh.pft.app.ui.common.FieldCheck
import dev.imagh.pft.app.ui.common.FieldError
import dev.imagh.pft.app.ui.common.FieldState
import dev.imagh.pft.app.ui.common.checkAmount
import dev.imagh.pft.app.ui.common.positive
import dev.imagh.pft.ledger.account.AccountRules
import dev.imagh.pft.ledger.loan.LoanDraft
import dev.imagh.pft.ledger.loan.LoanEdit
import dev.imagh.pft.ledger.loan.LoanLimits
import dev.imagh.pft.ledger.validation.LedgerLimits
import dev.imagh.pft.ledger.validation.Validation
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.loan.EmiSchedule
import java.time.LocalDate

/**
 * What a valid form holds, ready to become a draft or an edit.
 *
 * @property edit the fields every loan can change, trimmed; what an edit sends (plan §12 Q4).
 * @property firstEmiOn the first EMI's date: a new loan's choice, an edited loan's own (never sent).
 * @property emisPaid the EMIs already paid: likewise.
 * @property schedule where the EMIs are paid from and what happens when one falls due, or null with no schedule.
 */
internal class LoanValues(
    val edit: LoanEdit,
    val firstEmiOn: LocalDate,
    val emisPaid: Int,
    val schedule: EmiSchedule?,
) {
    /** The draft of a new loan; core validates it again. */
    fun toDraft(): LoanDraft =
        LoanDraft(
            lender = edit.lender,
            name = edit.name,
            accountFragment = edit.accountFragment,
            emiAmount = edit.emiAmount,
            firstEmiDate = firstEmiOn,
            tenureMonths = edit.tenureMonths,
            emisBeforeTracking = emisPaid,
            principal = edit.principal,
            interestRateBps = edit.interestRateBps,
        )
}

/**
 * The outcome of [validated].
 *
 * @property state the form to show: every field checked, with its error where it has one.
 * @property values the values when every field is valid, else null.
 */
internal class LoanEditVerdict(
    val state: LoanEditUiState,
    val values: LoanValues?,
)

/** The most EMIs paid before tracking a loan with no tenure may have (core: at most the longest tenure). */
private const val MOST_PAID_WITHOUT_TENURE = LoanLimits.MAX_TENURE_MONTHS

/**
 * Checks every field at once, so every error shows together: the lender and name through core's own
 * `Validation.requireName`, the amounts through `PaiseParser` and positivity, the fragment through
 * `AccountRules.requireMaskedIdentifier`, the rate through [RateText], and the tenure and EMIs already paid as ASCII
 * whole numbers ([DigitsText]): a tenure from 1 to 600 (on an edit, above the EMIs already paid, which are then a
 * fact and not checked, and above the EMIs its schedule starts after), and EMIs already paid from 0 to one fewer than
 * the tenure (0 to 600 with no tenure). Nothing is clamped: a refused field says so and keeps its text. Core checks
 * each again on save, and alone judges what needs the database or today (the account's state, how old the first
 * unpaid EMI is).
 */
internal fun LoanEditUiState.validated(): LoanEditVerdict {
    val lenderCheck = lender.check { Validation.requireName(it, LedgerLimits.MAX_NAME_LENGTH) }
    val nameCheck = name.check { Validation.requireOptionalName(it, LedgerLimits.MAX_NAME_LENGTH) }
    val emiCheck = emiAmount.checkAmount().positive()
    val principalCheck = principal.checkOptionalAmount()
    val fragmentCheck = fragment.check { AccountRules.requireMaskedIdentifier(it) }
    val rateCheck = rate.checkRate()
    val tenureCheck = tenure.checkOptionalWhole(tenureRange())
    val paidCheck = if (editing) null else emisPaid.checkPaid(tenureCheck.value)
    val accountError = if (tracking && accountId == null) FieldError.Required else null
    val checked =
        copy(
            lender = lenderCheck.state,
            name = nameCheck.state,
            emiAmount = emiCheck.state,
            tenure = tenureCheck.state,
            emisPaid = paidCheck?.state ?: emisPaid,
            principal = principalCheck.state,
            rate = rateCheck.state,
            fragment = fragmentCheck.state,
            accountError = accountError,
        )
    val refused =
        listOfNotNull(
            lenderCheck.state,
            nameCheck.state,
            emiCheck.state,
            principalCheck.state,
            fragmentCheck.state,
            rateCheck.state,
            tenureCheck.state,
            paidCheck?.state,
        ).any { it.error != null } ||
            accountError != null
    val lenderName = lenderCheck.value
    val emi = emiCheck.value
    val edit =
        if (lenderName != null && emi != null) {
            LoanEdit(
                lender = lenderName,
                name = nameCheck.value,
                accountFragment = fragmentCheck.value,
                emiAmount = emi,
                tenureMonths = tenureCheck.value,
                principal = principalCheck.value,
                interestRateBps = rateCheck.value,
            )
        } else {
            null
        }
    val paid = if (editing) fixedEmisPaid() else paidCheck?.value
    val values = if (refused || edit == null || paid == null) null else assemble(edit, paid)
    return LoanEditVerdict(checked, values)
}

/** The values of a valid form, or null if the form is not loaded (no first EMI date yet). */
private fun LoanEditUiState.assemble(
    edit: LoanEdit,
    paid: Int,
): LoanValues? {
    val first = firstEmiOn
    val account = accountId
    val schedule = if (tracking && account != null) EmiSchedule(account, mode) else null
    return if (first == null) null else LoanValues(edit, first, paid, schedule)
}

/** The EMIs already paid of the loan being edited: a stored fact, so it is read, never refused. */
private fun LoanEditUiState.fixedEmisPaid(): Int? =
    DigitsText.parseBounded(
        emisPaid.text,
        0..LoanLimits.MAX_TENURE_MONTHS,
    )

/**
 * The tenures the form takes: 1 to 600, and on an edit above the EMIs already paid and above the EMIs the loan's
 * schedule starts after (a schedule added late starts after more than were paid before tracking), so the schedule
 * keeps at least one EMI: core refuses an edit that leaves it none.
 */
private fun LoanEditUiState.tenureRange(): IntRange {
    val least = if (editing) maxOf(fixedEmisPaid() ?: 0, scheduleStartsAfter) + 1 else 1
    return least..LoanLimits.MAX_TENURE_MONTHS
}

/** This field's text as an optional whole number in [range]: blank is none (no value, no error). */
private fun FieldState.checkOptionalWhole(range: IntRange): FieldCheck<Int> {
    val number = DigitsText.parseBounded(text, range)
    return when {
        text.isBlank() -> FieldCheck(null, copy(error = null))
        number == null -> FieldCheck(null, copy(error = FieldError.OutOfRange(range.first, range.last)))
        else -> FieldCheck(number, copy(error = null))
    }
}

/**
 * This field's text as the EMIs already paid: required, and from 0 to one fewer than [tenure] (0 to 600 when there is
 * no valid tenure: a refused tenure says why on its own field).
 */
private fun FieldState.checkPaid(tenure: Int?): FieldCheck<Int> {
    val most = if (tenure != null) tenure - 1 else MOST_PAID_WITHOUT_TENURE
    val number = DigitsText.parseBounded(text, 0..most)
    return when {
        text.isBlank() -> FieldCheck(null, copy(error = FieldError.Required))
        number == null -> FieldCheck(null, copy(error = FieldError.OutOfRange(0, most)))
        else -> FieldCheck(number, copy(error = null))
    }
}

/** This field's text as an optional positive amount: blank is none (no value, no error). */
private fun FieldState.checkOptionalAmount(): FieldCheck<Paise> =
    if (text.isBlank()) FieldCheck(null, copy(error = null)) else checkAmount().positive()

/** This field's text as an optional rate in basis points: blank is none (no value, no error). */
private fun FieldState.checkRate(): FieldCheck<Int> {
    val bps = RateText.parseBps(text)
    return when {
        text.isBlank() -> FieldCheck(null, copy(error = null))
        bps == null -> FieldCheck(null, copy(error = FieldError.InvalidRate))
        else -> FieldCheck(bps, copy(error = null))
    }
}
