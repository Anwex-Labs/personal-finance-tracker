package dev.imagh.pft.app.ui.transactions

import dev.imagh.pft.R
import dev.imagh.pft.app.ui.common.formMessageRes
import dev.imagh.pft.ledger.validation.LedgerError

/** The record kind core's errors name for a loan (`LoanLinks`, `Loan.auditType`). */
private const val LOAN_KIND = "loan"

/** The record kind core's errors name for a goal (`GoalLinks`, `Goal.auditType`). */
private const val GOAL_KIND = "goal"

/**
 * This detail after core refused an action because the screen was stale, or null when [rule] is not such an answer
 * (the caller then treats it as a failure). Never carries a name, an id or an amount, only a fixed message:
 *
 * - a loan that is missing or deleted: "That loan no longer exists" (checked by the record kind, so a missing
 *   *transaction* is not taken for it);
 * - a goal that is missing or deleted: "That goal no longer exists"; an archived one: "That goal is archived";
 * - any other deleted record is the transaction itself: the screen leaves with "no longer exists";
 * - the transaction is already linked (to a loan, or a goal before a conversion), or is not an expense: the fixed
 *   text `LedgerError.formMessageRes` gives.
 *
 * The result is no longer busy.
 */
internal fun TransactionDetailUiState.refusedBy(rule: LedgerError): TransactionDetailUiState? =
    when {
        rule.isGone(LOAN_KIND) -> copy(busy = false, refusal = R.string.transaction_loan_gone)
        rule.isGone(GOAL_KIND) -> copy(busy = false, refusal = R.string.goals_not_found)
        rule is LedgerError.Archived && rule.what == GOAL_KIND ->
            copy(busy = false, refusal = R.string.transaction_goal_archived)
        rule is LedgerError.Deleted -> copy(busy = false, notFound = true)
        else -> rule.formMessageRes()?.let { copy(busy = false, refusal = it) }
    }

/** True for a [kind] that is missing or deleted (the kind is checked, so a missing transaction is not one). */
private fun LedgerError.isGone(kind: String): Boolean =
    (this is LedgerError.NotFound && what == kind) || (this is LedgerError.Deleted && what == kind)
