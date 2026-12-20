package dev.imagh.pft.app.ui.loans

import androidx.annotation.StringRes
import dev.imagh.pft.app.ui.common.FieldError
import dev.imagh.pft.app.ui.common.FieldState
import dev.imagh.pft.ledger.account.Account
import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.recurring.RuleMode
import java.time.LocalDate

/**
 * Everything the loan form shows (slice F6b, plan FD13).
 *
 * **Create-only fields** (fixed once the loan exists, plan §12 Q4): [firstEmiOn] and [emisPaid]. They decide the dates
 * of the EMI schedule, so while [editing] a change to one does nothing and the screen draws them as read-only facts.
 * Everything else stays editable.
 *
 * **The EMI schedule** is a new loan's choice ([tracking], default on) and an edited loan's fact: while [editing], a
 * loan that has a schedule shows its section (its account and mode stay editable, [tracking] is on and cannot be
 * turned off here: the schedule goes with the loan) and a loan that has none shows no section, **unless the form was
 * opened to give it one** ([scheduleMode], the loan detail's "Set up EMI schedule", F6c). See [scheduleShown].
 *
 * **Schedule mode** is an existing loan opened only to add its schedule: [editing] is true (the loan exists), [tracking]
 * is on and cannot be turned off, every field of the loan is a read-only fact and only the account and the mode
 * change; saving writes the schedule and nothing of the loan.
 *
 * @property editing true when an existing loan is edited, false when one is created.
 * @property loaded false until the accounts (and the loan being edited) have been read, so nothing is drawn and no
 *   "not found" is said before the answer is known.
 * @property notFound true when the loan asked for does not exist, was deleted, or the id was not an id at all (an
 *   untrusted navigation argument), or vanished while the form was open; the route then leaves the screen.
 * @property lender who lent the money, as typed (required), with its error.
 * @property name an optional name to tell two loans from one lender apart, as typed, with its error.
 * @property emiAmount the monthly instalment in rupees as typed, with its error.
 * @property firstEmiOn the date of the loan's first EMI ever; null until [loaded], then today by default. Create only.
 * @property tenure the number of EMIs in all, as typed (ASCII digits, optional), with its error.
 * @property emisPaid how many EMIs were paid before tracking began, as typed ("0" by default), with its error.
 *   Create only.
 * @property principal the amount borrowed in rupees as typed (optional), with its error.
 * @property rate the yearly interest rate in percent as typed (optional, up to two decimals), with its error.
 * @property fragment the last four digits of the loan account as typed (optional), with its error.
 * @property tracking true when the loan's upcoming EMIs are tracked ("Track upcoming EMIs").
 * @property accountId the account each EMI is paid from; null until chosen. Used only while [tracking].
 * @property accountError why the account is refused, or null.
 * @property mode what happens when an EMI falls due: "Ask me first" ([RuleMode.CONFIRM], the default, plan §12 Q11)
 *   or "Add automatically".
 * @property accounts the accounts "Pays from" offers: active ones only, in the account service's order.
 * @property accountNames the name of every account, archived ones included (an edited schedule may keep one).
 * @property today the day the defaults were worked out for (the clock's zone); null until [loaded].
 * @property saving true from a valid Save until the save finishes; the screen disables Save.
 * @property saved true once the loan is saved; the route then leaves the screen.
 * @property scheduleMode true when an existing loan with no schedule was opened to give it one (see above).
 * @property linkedEmis in [scheduleMode], how many live EMIs the loan already has: the schedule starts after them (core
 *   counts them as paid), so the preview and the "too long ago" fact count them with [emisPaid]. Zero otherwise.
 * @property scheduleStartsAfter on an edit of a loan that has a schedule, how many EMIs that schedule starts after
 *   (the EMIs paid before tracking, plus any linked when the schedule was added late). The tenure must be above it, or
 *   the schedule would have no EMI left. Zero for a loan with no schedule and for a new loan.
 * @property purchaseRefusal the string resource of a fixed message when core refused to convert the purchase this form
 *   was opened for, because it was linked to a loan or became an income since (the whole save was rolled back), else
 *   null. Cleared by the next Save.
 * @property saveFailed true after an unexpected failure to save: the screen shows a fixed "try again" message,
 *   cleared by editing a field or submitting again; the typed text is kept.
 */
internal data class LoanEditUiState(
    val editing: Boolean = false,
    val loaded: Boolean = false,
    val notFound: Boolean = false,
    val lender: FieldState = FieldState(),
    val name: FieldState = FieldState(),
    val emiAmount: FieldState = FieldState(),
    val firstEmiOn: LocalDate? = null,
    val tenure: FieldState = FieldState(),
    val emisPaid: FieldState = FieldState(DEFAULT_EMIS_PAID),
    val principal: FieldState = FieldState(),
    val rate: FieldState = FieldState(),
    val fragment: FieldState = FieldState(),
    val tracking: Boolean = true,
    val accountId: AccountId? = null,
    val accountError: FieldError? = null,
    val mode: RuleMode = RuleMode.CONFIRM,
    val accounts: List<Account> = emptyList(),
    val accountNames: Map<AccountId, String> = emptyMap(),
    val today: LocalDate? = null,
    val saving: Boolean = false,
    val saved: Boolean = false,
    val saveFailed: Boolean = false,
    val scheduleMode: Boolean = false,
    val linkedEmis: Int = 0,
    val scheduleStartsAfter: Int = 0,
    @StringRes val purchaseRefusal: Int? = null,
) {
    /**
     * True when the EMI schedule section is drawn: a new loan always, an edited one only if it has a schedule or was
     * opened to be given one.
     */
    val scheduleShown: Boolean get() = tracking || !editing

    /**
     * True in [scheduleMode] when the first EMI to track is more than a year back even after counting the loan's linked
     * EMIs: core would refuse the schedule for good (the EMIs already paid are fixed), so the form says so itself, in
     * one fixed sentence, instead of asking for a change the user cannot make.
     */
    val scheduleTooOld: Boolean get() = scheduleMode && today?.let(::startsTooLongAgo) == true

    internal companion object {
        /** The "EMIs already paid" a new loan starts with. */
        const val DEFAULT_EMIS_PAID = "0"
    }
}

/**
 * One edit of the form, the single entry point of [LoanEditViewModel.onChange] (a form this wide would otherwise pass
 * detekt's function limit with one handler per field). A change to a create-only field is ignored while editing.
 */
internal sealed interface LoanEditChange {
    /** The lender field was edited to [text]. */
    data class Lender(
        val text: String,
    ) : LoanEditChange

    /** The name field was edited to [text]. */
    data class Name(
        val text: String,
    ) : LoanEditChange

    /** The EMI amount field was edited to [text]. */
    data class EmiAmount(
        val text: String,
    ) : LoanEditChange

    /** "First EMI on" was picked. Create only. */
    data class FirstEmi(
        val date: LocalDate,
    ) : LoanEditChange

    /** The tenure field was edited to [text]. */
    data class Tenure(
        val text: String,
    ) : LoanEditChange

    /** The "EMIs already paid" field was edited to [text]. Create only. */
    data class EmisPaid(
        val text: String,
    ) : LoanEditChange

    /** The principal field was edited to [text]. */
    data class Principal(
        val text: String,
    ) : LoanEditChange

    /** The interest rate field was edited to [text]. */
    data class Rate(
        val text: String,
    ) : LoanEditChange

    /** The loan account's last four digits were edited to [text]. */
    data class Fragment(
        val text: String,
    ) : LoanEditChange

    /** "Track upcoming EMIs" was switched on or off. Create only. */
    data class Track(
        val on: Boolean,
    ) : LoanEditChange

    /** "Pays from" was picked. */
    data class PaysFrom(
        val id: AccountId,
    ) : LoanEditChange

    /** "When due" was chosen. */
    data class Mode(
        val mode: RuleMode,
    ) : LoanEditChange
}
