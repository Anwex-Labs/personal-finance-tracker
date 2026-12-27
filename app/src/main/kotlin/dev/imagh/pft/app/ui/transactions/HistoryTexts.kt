package dev.imagh.pft.app.ui.transactions

import androidx.annotation.StringRes
import dev.imagh.pft.R
import dev.imagh.pft.app.ui.common.MomentWords
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.TxnState

/**
 * The fields a transaction history line can name, each with the string resource of its label (an `Int`, so this
 * file stays free of any lookup and a test needs no resources).
 *
 * @property label the label's string resource.
 */
internal enum class HistoryField(
    @StringRes val label: Int,
) {
    AMOUNT(R.string.history_field_amount),
    DATE(R.string.transaction_date_label),
    ACCOUNT(R.string.transaction_account_label),
    FROM_ACCOUNT(R.string.transaction_from_label),
    TO_ACCOUNT(R.string.transaction_to_label),
    TITLE(R.string.history_field_title),
    DESCRIPTION(R.string.transaction_detail_note),
    BANK_REF(R.string.transaction_detail_bank_ref),
    STATUS(R.string.transaction_detail_status),
    TYPE(R.string.transaction_type_label),
    CATEGORY(R.string.transaction_detail_category),
    TAGS(R.string.transaction_detail_tags),
    NOTE(R.string.transaction_detail_item_note),
    BUDGETS(R.string.transaction_detail_budgets),
}

/**
 * The titles of a transaction's own entries.
 *
 * @property created the transaction was created.
 * @property edited a field changed.
 * @property deleted it was deleted.
 * @property restored it was brought back.
 */
internal class HistoryTitles(
    val created: String,
    val edited: String,
    val deleted: String,
    val restored: String,
)

/**
 * The words about one item (line), each given the item's label ("Item 2").
 *
 * @property added the title of an item added later.
 * @property removed the title of an item removed.
 * @property restored the title of an item brought back.
 * @property label the label of an item at a position, or of an item whose position is not known (null).
 * @property change one change of an item: its label and the change text.
 */
internal class ItemWords(
    val added: (String) -> String,
    val removed: (String) -> String,
    val restored: (String) -> String,
    val label: (Int?) -> String,
    val change: (String, String) -> String,
)

/**
 * How a changed field is phrased.
 *
 * @property field the label of a field.
 * @property change a changed field: the label, the old value and the new value ("Amount ₹200.00 → ₹250.00").
 * @property fact a field with a value and no old one ("Category Groceries"), for an item that was added.
 */
internal class ChangeWords(
    val field: (HistoryField) -> String,
    val change: (String, String, String) -> String,
    val fact: (String, String) -> String,
)

/**
 * How a value reads.
 *
 * @property none the text of a value that was not set.
 * @property unknown the text of an id, a number or a date that cannot be read, so no raw value is ever shown.
 * @property typeLabel the word for a type.
 * @property stateLabel the word for a state.
 */
internal class ValueWords(
    val none: String,
    val unknown: String,
    val typeLabel: (TransactionType) -> String,
    val stateLabel: (TxnState) -> String,
)

/**
 * How a change of a transaction's loan link reads (slice F7a).
 *
 * @property linked the transaction became an EMI of the loan with this name ("Linked to loan Home loan").
 * @property unlinked the transaction stopped being an EMI.
 * @property converted the purchase was converted into the loan with this name ("Converted to EMI · iPhone EMI").
 * @property conversionUndone the purchase is no longer converted.
 */
internal class LoanLinkWords(
    val linked: (String) -> String,
    val unlinked: String,
    val converted: (String) -> String,
    val conversionUndone: String,
)

/**
 * How a change of a transaction's goal link reads (slice G6b).
 *
 * @property added the transaction counts towards the goal with this name ("Added to goal Emergency fund"), which is
 *   also how a move to another goal reads.
 * @property removed the transaction stopped counting towards a goal.
 */
internal class GoalLinkWords(
    val added: (String) -> String,
    val removed: String,
)

/**
 * How a change of what a transaction is linked to reads.
 *
 * @property loans the loan link's words.
 * @property goals the goal link's words.
 */
internal class LinkWords(
    val loans: LoanLinkWords,
    val goals: GoalLinkWords,
)

/**
 * The words and formats a history needs, already translated by the screen, so the mapper stays a pure function and
 * a test needs no resources (the same split as [RowTexts]).
 */
internal class HistoryTexts(
    val titles: HistoryTitles,
    val item: ItemWords,
    val changes: ChangeWords,
    val values: ValueWords,
    val moment: MomentWords,
    val links: LinkWords,
)
