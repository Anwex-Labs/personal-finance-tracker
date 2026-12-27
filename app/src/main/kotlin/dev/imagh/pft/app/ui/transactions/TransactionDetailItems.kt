package dev.imagh.pft.app.ui.transactions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import dev.imagh.pft.R
import dev.imagh.pft.app.ui.common.GroupedSection
import dev.imagh.pft.app.ui.common.MoneySemantic
import dev.imagh.pft.app.ui.common.MoneySize
import dev.imagh.pft.app.ui.common.MoneyText
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.ledger.transaction.TransactionLine

/**
 * The items of a transaction with more than one: one row each with its place ("Item 2 · Stationery"), its tags and
 * note under it and its amount at the end, in the transaction's own money meaning.
 */
@Composable
internal fun ItemsList(
    state: TransactionDetailUiState,
    detail: TransactionDetail,
) {
    val unknown = stringResource(R.string.transaction_unknown_account)
    val uncategorised = stringResource(R.string.transaction_uncategorised)
    val semantic = TransactionRowMapper.semanticOf(detail.transaction.type)
    GroupedSection {
        detail.lines.forEachIndexed { index, line ->
            row {
                val category = line.categoryId?.let { state.names.categories[it]?.name ?: unknown } ?: uncategorised
                val title = stringResource(R.string.transaction_detail_item, index + 1, category)
                val extra = listOfNotNull(tagNames(line.tagIds, state, unknown).ifEmpty { null }, line.note)
                ItemRow(title, extra.joinToString(" · "), line, semantic)
            }
        }
    }
}

@Composable
private fun ItemRow(
    title: String,
    supporting: String,
    line: TransactionLine,
    semantic: MoneySemantic,
) {
    val spacing = PftTheme.spacing
    Row(
        Modifier
            .fillMaxWidth()
            .padding(
                horizontal = spacing.lg,
                vertical = spacing.md,
            ).semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyLarge)
            if (supporting.isNotEmpty()) {
                Text(
                    supporting,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        MoneyText(line.amount, semantic, size = MoneySize.Row)
    }
}
