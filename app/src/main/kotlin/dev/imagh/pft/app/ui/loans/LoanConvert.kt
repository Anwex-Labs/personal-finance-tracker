package dev.imagh.pft.app.ui.loans

import dev.imagh.pft.app.ui.common.FieldState
import dev.imagh.pft.app.ui.transactions.RUPEE_SIGN
import dev.imagh.pft.ledger.account.Account
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.ledger.time.AnchoredDates
import dev.imagh.pft.ledger.transaction.LedgerTransaction
import dev.imagh.pft.ledger.transaction.TransactionService
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.money.PaiseFormat
import java.time.ZoneId

/** What a stored transaction id looks like: the 36-character lowercase UUID text every entity id is. */
private val ID_TEXT = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")

/**
 * The purchase the loan form was opened to convert (slice F7a, plan FD13): the route's `convert=<transactionId>`.
 * **The argument is untrusted text.** It is read strictly (it must be an id's exact shape, so a blank, padded,
 * oversized or hostile text is never looked up) and then judged against the stored transaction: only a live
 * **expense** with **no loan link yet** that counts towards **no goal** can be converted. Anything else gives no
 * purchase, and the form opens as an ordinary empty one that converts nothing (the same way the form ignores
 * `schedule=1` for a loan it does not fit).
 *
 * A read only; the conversion itself is written with the loan, in one transaction (`LoanScheduleService.create`).
 *
 * @param rawId the route's `convert` argument as it arrived.
 * @param transactions reads the transaction.
 */
internal class ConvertRequest(
    private val rawId: String,
    private val transactions: TransactionService,
) {
    /** The purchase to convert, or null when the argument names none that can be converted. */
    suspend fun purchase(): LedgerTransaction? {
        if (!ID_TEXT.matches(rawId)) return null
        val found = transactions.get(TransactionId(rawId))?.transaction
        return found?.takeIf {
            it.type == TransactionType.EXPENSE &&
                it.loanId == null &&
                it.neutralisedByLoanId == null &&
                it.goalId == null
        }
    }
}

/**
 * This new-loan form filled in from [purchase], paid from [account] (slice F7a):
 * - the **lender** is the account's issuer, else its name;
 * - the **principal** is the purchase amount;
 * - the **first EMI** is a month after the purchase day in [zone], by core's month-anchored dates (31 Jan gives the
 *   last day of February);
 * - **Pays from** is the purchase's account, if it is still one the form offers (an archived one is left to choose);
 * - the EMI amount, the tenure and every other field are left empty for the user.
 */
internal fun LoanEditUiState.convertedFrom(
    purchase: LedgerTransaction,
    account: Account,
    zone: ZoneId,
): LoanEditUiState {
    val bought = purchase.occurredAt.atZone(zone).toLocalDate()
    return copy(
        lender = FieldState(account.issuer?.takeIf { it.isNotBlank() } ?: account.name),
        principal = FieldState(PaiseFormat.format(purchase.amount).removePrefix(RUPEE_SIGN)),
        firstEmiOn = AnchoredDates.monthsFrom(bought, 1),
        accountId = purchase.accountId.takeIf { id -> accounts.any { it.meta.id == id } },
    )
}
