package dev.imagh.pft.ledger.transaction

import dev.imagh.pft.ledger.entity.EntityMeta
import dev.imagh.pft.ledger.entity.LedgerEntity
import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.ids.GoalId
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.money.Paise
import java.time.Instant

/**
 * One transaction's **payment facts** (PRD L-1, L-9): what moved, how much, when, and on which
 * account. Its classification (category, tags, note) lives on its [TransactionLine]s, never here.
 *
 * **The sum invariant** (hardcoded, CLAUDE.md §3.8): a live transaction has at least one live line,
 * and its live lines' amounts add up exactly to [amount]. [TransactionService] and
 * [TransferService] are the only writers of the payment facts and the lines, and both write lines through
 * [TransactionLines], which checks the sum before anything is committed ([Breakdown], then a re-read). The loan
 * links ([loanId], [neutralisedByLoanId]) are written by `dev.imagh.pft.ledger.loan.LoanLinks` alone, as an
 * audited UPDATE that changes those two fields and nothing else (so the sum cannot be affected). Likewise the
 * goal link ([goalId]) is written by `dev.imagh.pft.ledger.goal.GoalLinks` alone, as an audited UPDATE that
 * changes that field and nothing else.
 *
 * Built only by [TransactionService] and [TransferService], which validate and trim the values (a loan or goal
 * link is set afterwards, by copying a stored one).
 *
 * @param type expense, income or a transfer leg.
 * @param direction [Direction.OUT] for an expense, [Direction.IN] for an income; a transfer leg stores
 *   its own.
 * @param amount positive paise, at most [dev.imagh.pft.ledger.validation.LedgerLimits.MAX_AMOUNT].
 * @param occurredAt when the money moved.
 * @param accountId the account it moved on (L-9).
 * @param title the payee or merchant, trimmed, or null when there is none (slice C Q3): a list row then
 *   shows the category.
 * @param description a longer free-text note, or null.
 * @param state whether the user has confirmed it (L-6): manual entries are verified.
 * @param source where it came from.
 * @param bankRef the bank's reference (UTR, UPI or cheque number), or null (PRD X-1). Sensitive: never
 *   logged.
 * @param sourceMessageId the id of the SMS or email it was parsed from, or null (M1b).
 * @param accountFragment the account digits the message named, or null (M1b). Sensitive: never logged.
 * @param transferGroupId the id both legs of a transfer share, or null for an expense or income.
 * @param budgetIds the budgets this expense is assigned to (plan BD16), in no order; empty for none, and
 *   always empty for an income or a transfer leg. It belongs to the transaction, not its lines: a budget
 *   that counts by assignment takes the whole amount. Audited as the single key `budget_ids` (the ids
 *   sorted as text and joined with `,`, null for none) and stored in the join table `budget_transaction`.
 * @param loanId the loan this expense is an EMI of (slice F, plan FD4), or null. Only an expense can be one.
 *   Audited as `loan_id`. Written only by `LoanLinks`, never by [TransactionService] (which keeps it).
 * @param neutralisedByLoanId the loan this purchase was converted into (slice F, FD4), or null: the purchase is
 *   then left out of totals, budgets and balances because the loan's EMIs stand for it. Only an expense can be
 *   converted. Audited as `neutralised_by_loan_id`. An EMI is never itself converted, so at most one of the two
 *   links is set.
 * @param goalId the goal this transaction is a contribution to (slice G, plan GD4), or null. An expense, an
 *   income or the incoming leg of a transfer can be one (never the outgoing leg, so a transfer counts once), and
 *   so can an EMI; a converted purchase cannot (GD5). Audited as `goal_id`. Written only by `GoalLinks`;
 *   [TransactionService] and [TransferService] keep it.
 *
 * Construction **fails closed** with `IllegalArgumentException` (a fixed message that names no loan or goal):
 * when both loan links are set; when either is set on anything but an expense; when a goal is set on a transfer
 * leg that is not [Direction.IN]; or when a goal is set on a converted purchase. A stored row is rebuilt through
 * this constructor, so the Room mapper inherits the rules.
 */
data class LedgerTransaction(
    override val meta: EntityMeta<TransactionId>,
    val type: TransactionType,
    val direction: Direction,
    val amount: Paise,
    val occurredAt: Instant,
    val accountId: AccountId,
    val title: String?,
    val description: String?,
    val state: TxnState,
    val source: TxnSource,
    val bankRef: String?,
    val sourceMessageId: String?,
    val accountFragment: String?,
    val transferGroupId: String?,
    val budgetIds: Set<BudgetId> = emptySet(),
    val loanId: LoanId? = null,
    val neutralisedByLoanId: LoanId? = null,
    val goalId: GoalId? = null,
) : LedgerEntity<TransactionId, LedgerTransaction> {
    init {
        require(loanId == null || neutralisedByLoanId == null) { "An EMI is not also a converted purchase" }
        require((loanId == null && neutralisedByLoanId == null) || type == TransactionType.EXPENSE) {
            "Only an expense can be linked to a loan"
        }
        require(goalId == null || type != TransactionType.TRANSFER || direction == Direction.IN) {
            "A goal on a transfer belongs to its incoming leg"
        }
        require(goalId == null || neutralisedByLoanId == null) { "A converted purchase is not a goal contribution" }
    }

    override val auditType = "ledger_transaction"

    override fun auditFields(): Map<String, String?> =
        mapOf(
            "type" to type.name,
            "direction" to direction.name,
            "amount" to amount.value.toString(),
            "occurred_at" to occurredAt.toString(),
            "account_id" to accountId.value,
            "title" to title,
            "description" to description,
            "state" to state.name,
            "source" to source.name,
            "bank_ref" to bankRef,
            "source_message_id" to sourceMessageId,
            "account_fragment" to accountFragment,
            "transfer_group_id" to transferGroupId,
            "budget_ids" to
                budgetIds
                    .map { it.value }
                    .sorted()
                    .joinToString(",")
                    .ifEmpty { null },
            "loan_id" to loanId?.value,
            "neutralised_by_loan_id" to neutralisedByLoanId?.value,
            "goal_id" to goalId?.value,
        )

    override fun withMeta(meta: EntityMeta<TransactionId>) = copy(meta = meta)
}
