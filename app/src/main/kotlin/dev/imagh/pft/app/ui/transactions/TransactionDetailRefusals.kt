package dev.imagh.pft.app.ui.transactions

import dev.imagh.pft.R
import dev.imagh.pft.app.ui.common.formMessageRes
import dev.imagh.pft.ledger.validation.LedgerError

/** The record kind core's errors name for a loan (`LoanLinks`, `Loan.auditType`). */
private const val LOAN_KIND = "loan"

/**
 * This detail after core refused an action because the screen was stale, or null when [rule] is not such an answer
 * (the caller then treats it as a failure). Never carries a name, an id or an amount, only a fixed message:
 *
 * - a loan that is missing or deleted: "That loan no longer exists" (checked by the record kind, so a missing
 *   *transaction* is not taken for it);
 * - any other deleted record is the transaction itself: the screen leaves with "no longer exists";
 * - the transaction is already linked, or is not an expense: the fixed text `LedgerError.formMessageRes` gives.
 *
 * The result is no longer busy.
 */
internal fun TransactionDetailUiState.refusedBy(rule: LedgerError): TransactionDetailUiState? =
    when {
        rule.isLoanGone() -> copy(busy = false, refusal = R.string.transaction_loan_gone)
        rule is LedgerError.Deleted -> copy(busy = false, notFound = true)
        else -> rule.formMessageRes()?.let { copy(busy = false, refusal = it) }
    }

/** True for a loan that is missing or deleted (the record kind is checked, so a missing transaction is not one). */
private fun LedgerError.isLoanGone(): Boolean =
    (this is LedgerError.NotFound && what == LOAN_KIND) || (this is LedgerError.Deleted && what == LOAN_KIND)
