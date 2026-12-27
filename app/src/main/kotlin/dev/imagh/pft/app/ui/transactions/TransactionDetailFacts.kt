package dev.imagh.pft.app.ui.transactions

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import dev.imagh.pft.R
import dev.imagh.pft.app.ui.common.GroupedSection
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.ids.TagId
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.TxnState
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** One label and its value in the facts island. */
private class Fact(
    val label: String,
    val value: String,
    val onClick: (() -> Unit)? = null,
)

/**
 * The facts of [detail] as one island of label-and-value rows: the account (a transfer: from and to), the date and
 * time in the user's zone, the category, tags and note of a single item, the budgets, the note, the bank reference
 * and the status. A value that is not set is left out, never shown as blank. Names come from [TransactionDetailUiState.names]
 * (archived ones included); one that is missing reads as the unknown word, never as an id.
 *
 * The **Loan** fact (slice F7a) sits after the budgets: "EMI · Home loan" or "Converted to EMI · iPhone EMI". It is a
 * button that calls [onOpenLoan] with the loan's id, unless the loan was deleted: then it reads "deleted loan" in the
 * name's place and is plain text.
 *
 * The **Goal** fact (slice G6b) follows it: the goal's name (archived ones included), a button that calls [onOpenGoal]
 * with the goal's id, unless the goal was deleted: then it reads "deleted goal" and is plain text.
 *
 * @param state what to show.
 * @param detail the transaction.
 * @param onOpenLoan opens the detail of the loan the transaction is linked to.
 * @param onOpenGoal opens the detail of the goal the transaction counts towards.
 */
@Composable
internal fun FactsSection(
    state: TransactionDetailUiState,
    detail: TransactionDetail,
    onOpenLoan: (String) -> Unit = {},
    onOpenGoal: (String) -> Unit = {},
) {
    val zone = state.zone
    val formatter =
        remember(zone) { DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withZone(zone) }
    val facts =
        accountFacts(state, detail, formatter) +
            itemFacts(state, detail) +
            budgetFacts(state, detail) +
            loanFacts(state.loanFact, onOpenLoan) +
            goalFacts(state.goalFact, onOpenGoal) +
            noteFacts(detail)
    GroupedSection { facts.forEach { fact -> row(onClick = fact.onClick) { FactRow(fact) } } }
}

/** The account (a transfer's two) and the date and time; a name the lookups do not have reads as the unknown word. */
@Composable
private fun accountFacts(
    state: TransactionDetailUiState,
    detail: TransactionDetail,
    formatter: DateTimeFormatter,
): List<Fact> {
    val unknown = stringResource(R.string.transaction_unknown_account)
    val into = detail.into

    fun name(id: AccountId) = state.names.accounts[id] ?: unknown
    val accounts =
        if (into == null) {
            listOf(Fact(stringResource(R.string.transaction_account_label), name(detail.transaction.accountId)))
        } else {
            listOf(
                Fact(stringResource(R.string.transaction_from_label), name(detail.transaction.accountId)),
                Fact(stringResource(R.string.transaction_to_label), name(into.accountId)),
            )
        }
    val date = formatter.format(detail.transaction.occurredAt)
    return accounts + Fact(stringResource(R.string.transaction_date_label), date)
}

/** A single item's category (not for a transfer), tags and note: with several items they are in the Items section. */
@Composable
private fun itemFacts(
    state: TransactionDetailUiState,
    detail: TransactionDetail,
): List<Fact> {
    val single = detail.lines.singleOrNull() ?: return emptyList()
    val unknown = stringResource(R.string.transaction_unknown_account)
    val category =
        if (detail.transaction.type == TransactionType.TRANSFER) {
            null
        } else {
            val name = single.categoryId?.let { state.names.categories[it]?.name ?: unknown }
            Fact(
                stringResource(R.string.transaction_detail_category),
                name ?: stringResource(R.string.transaction_uncategorised),
            )
        }
    val tags =
        tagNames(single.tagIds, state, unknown).takeIf { it.isNotEmpty() }?.let {
            Fact(stringResource(R.string.transaction_detail_tags), it)
        }
    val note = single.note?.let { Fact(stringResource(R.string.transaction_detail_item_note), it) }
    return listOfNotNull(category, tags, note)
}

/**
 * The budgets the transaction is assigned to (slice D D4g), by name sorted without regard to case, archived and
 * deleted ones included; one with no name reads as unknown, never as an id. Left out when there are none.
 */
@Composable
private fun budgetFacts(
    state: TransactionDetailUiState,
    detail: TransactionDetail,
): List<Fact> {
    val ids = detail.transaction.budgetIds
    if (ids.isEmpty()) return emptyList()
    val unknown = stringResource(R.string.transaction_unknown_account)
    val names =
        ids
            .map { state.names.budgets[it] ?: unknown }
            .sortedWith(TAG_ORDER)
            .joinToString(", ")
    return listOf(Fact(stringResource(R.string.transaction_detail_budgets), names))
}

/**
 * The loan the transaction is an EMI of or was converted into (slice F7a), or nothing without a link. A loan that is
 * gone has no name, so [LoanFact.name] is replaced by the "deleted loan" words and the row cannot be tapped.
 */
@Composable
private fun loanFacts(
    fact: LoanFact?,
    onOpenLoan: (String) -> Unit,
): List<Fact> {
    if (fact == null) return emptyList()
    val name = fact.name ?: stringResource(R.string.transaction_loan_deleted)
    val value =
        stringResource(if (fact.converted) R.string.transaction_loan_converted else R.string.transaction_loan_emi, name)
    return listOf(
        Fact(
            stringResource(R.string.transaction_detail_loan),
            value,
            onClick = { onOpenLoan(fact.loanId) }.takeIf { fact.tappable },
        ),
    )
}

/**
 * The goal the transaction counts towards (slice G6b), or nothing without one. A goal that is gone has no name, so the
 * "deleted goal" words stand in its place and the row cannot be tapped.
 */
@Composable
private fun goalFacts(
    fact: GoalFact?,
    onOpenGoal: (String) -> Unit,
): List<Fact> {
    if (fact == null) return emptyList()
    return listOf(
        Fact(
            stringResource(R.string.transaction_detail_goal),
            fact.name ?: stringResource(R.string.transaction_goal_deleted),
            onClick = { onOpenGoal(fact.goalId) }.takeIf { fact.tappable },
        ),
    )
}

/** The note, the bank reference and the status; an unset one is left out. */
@Composable
private fun noteFacts(detail: TransactionDetail): List<Fact> {
    val transaction = detail.transaction
    val verified = transaction.state == TxnState.VERIFIED && detail.into?.state != TxnState.UNVERIFIED
    val status = stringResource(if (verified) R.string.transaction_verified else R.string.transaction_needs_review)
    return listOfNotNull(
        transaction.description?.let { Fact(stringResource(R.string.transaction_detail_note), it) },
        transaction.bankRef?.let { Fact(stringResource(R.string.transaction_detail_bank_ref), it) },
        Fact(stringResource(R.string.transaction_detail_status), status),
    )
}

/** Tag names sorted by name without regard to case, then exactly; a tag with no name reads as unknown. */
internal fun tagNames(
    ids: Set<TagId>,
    state: TransactionDetailUiState,
    unknown: String,
): String =
    ids
        .map { state.names.tags[it] ?: unknown }
        .sortedWith(String.CASE_INSENSITIVE_ORDER.thenBy { it })
        .joinToString(", ")

@Composable
private fun FactRow(fact: Fact) {
    val spacing = PftTheme.spacing
    // One merged node: "Account, HDFC", spoken once.
    Column(
        Modifier
            .fillMaxWidth()
            .padding(
                horizontal = spacing.lg,
                vertical = spacing.md,
            ).semantics(mergeDescendants = true) {},
    ) {
        Text(
            fact.label,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelMedium,
        )
        Text(fact.value, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyLarge)
    }
}
