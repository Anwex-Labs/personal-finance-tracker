package dev.imagh.pft.app.ui.transactions

import dev.imagh.pft.app.ui.common.GlyphSource
import dev.imagh.pft.app.ui.common.MoneySemantic
import dev.imagh.pft.app.ui.common.TransactionRowModel
import dev.imagh.pft.app.ui.common.toGlyphSource
import dev.imagh.pft.app.ui.nav.SharedElements
import dev.imagh.pft.app.ui.theme.PftSymbol
import dev.imagh.pft.ledger.query.LedgerEntry
import dev.imagh.pft.ledger.transaction.LedgerTransaction
import dev.imagh.pft.ledger.transaction.TransactionLine
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.TxnState
import dev.imagh.pft.money.Paise
import dev.imagh.pft.money.PaiseFormat

/** What a transfer's meta puts between the source and the target account. */
private const val TRANSFER_ARROW = " → "

/**
 * The words a row needs that are not data, already translated by the screen, so the mapper stays a pure
 * function and a test needs no resources.
 *
 * @property items "3 items" for a count of lines.
 * @property typeLabel the name of a transaction type ("Expense"), a title's last fallback.
 * @property uncategorised the category text of a line with no category.
 * @property unknown the name shown for an account that is not in the lookups, so no row reads blank.
 * @property partOf "of ₹2,000.00" from the formatted whole, for a row that shows only the part a budget counts.
 */
internal class RowTexts(
    val items: (Int) -> String,
    val typeLabel: (TransactionType) -> String,
    val uncategorised: String,
    val unknown: String,
    val partOf: (String) -> String,
)

/**
 * Everything specific to drawing a ledger entry in the shared `TransactionRow` (Cobalt plan K5): which
 * glyph, which words and which money meaning. The row block stays ignorant of the ledger; this is the
 * only place that knows (the same split as `AccountRowMapper`).
 *
 * - **One line:** its category's glyph and colour, its name as the meta's first part, and the title (a
 *   blank title falls back to the category name, then to the type's label, slice C Q3).
 * - **Several lines:** the long receipt and "n items", whatever the lines' categories; a blank title falls
 *   back to the type's label.
 * - **A transfer:** the transfer glyph, "from → to" as the account, no category, an unsigned
 *   [MoneySemantic.Transfer] amount.
 * - **Money:** the amount is the transaction's own magnitude (never negative) and the type is the
 *   semantic, so an expense is neutral and an income green (plan D5).
 * - **A converted purchase** (`neutralisedByLoanId` is set, slice F FD6) is flagged
 *   [TransactionRowModel.convertedToEmi] and keeps its amount; the row block says it as a "Converted to EMI" chip,
 *   or in its meta line when "Needs review" holds the one chip slot. An EMI (`loanId`) is an ordinary expense and
 *   gets nothing. The flag needs no loan lookup, so a purchase whose loan was deleted is still marked.
 */
internal object TransactionRowMapper {
    /**
     * The row for [entry], with names from [names] and words from [texts]. The row is tappable only when
     * [onClick] is given; a tappable row also carries the shared-element key its detail grows from
     * ([SharedElements.transaction] of [routeId]), so the row and the detail it opens move as one (slice C C6).
     *
     * [shown] is for a list of what a **budget counts** (slice D): the part of an expense that counts, which
     * becomes the row's amount, with the whole as the row's [TransactionRowModel.partOf] ("of ₹2,000.00") when it
     * is smaller than the whole. Null (the default) leaves the row exactly as it was.
     *
     * @throws IllegalArgumentException if [shown] is given for a transfer, or is not above zero and at most the
     *   transaction's amount.
     */
    fun toModel(
        entry: LedgerEntry,
        names: NameLookups,
        texts: RowTexts,
        shown: Paise? = null,
        onClick: (() -> Unit)? = null,
    ): TransactionRowModel =
        when (entry) {
            is LedgerEntry.Single -> single(entry, names, texts, onClick).showing(entry, shown, texts)
            is LedgerEntry.Transfer -> {
                require(shown == null) { "a transfer is never counted by a budget" }
                transfer(entry, names, texts, onClick)
            }
        }.let { model ->
            if (onClick == null) model else model.copy(sharedKey = SharedElements.transaction(entry.routeId()))
        }

    /** This row showing only [shown] of the expense: that part as the amount, the whole as [partOf]. */
    private fun TransactionRowModel.showing(
        entry: LedgerEntry.Single,
        shown: Paise?,
        texts: RowTexts,
    ): TransactionRowModel {
        if (shown == null) return this
        val whole = entry.transaction.amount
        require(shown > Paise.ZERO && shown <= whole) { "a shown part is above zero and at most the whole" }
        return if (shown == whole) this else copy(amount = shown, partOf = texts.partOf(PaiseFormat.format(whole)))
    }

    private fun single(
        entry: LedgerEntry.Single,
        names: NameLookups,
        texts: RowTexts,
        onClick: (() -> Unit)?,
    ): TransactionRowModel {
        val transaction = entry.transaction
        val face = faceOf(entry, names, texts)
        return TransactionRowModel(
            title = transaction.titleOr(face.fallbackTitle),
            glyph = face.glyph,
            colourKey = face.colourKey,
            category = face.category,
            account = names.accounts[transaction.accountId] ?: texts.unknown,
            amount = transaction.amount,
            semantic = semanticOf(transaction.type),
            needsReview = transaction.state == TxnState.UNVERIFIED,
            convertedToEmi = transaction.neutralisedByLoanId != null,
            tags = tagNames(entry.lines, names),
            onClick = onClick,
        )
    }

    /** What a single-transaction row draws for its lines, and the title it falls back to when it has none. */
    private class Face(
        val glyph: GlyphSource,
        val colourKey: String?,
        val category: String?,
        val fallbackTitle: String,
    )

    private fun faceOf(
        entry: LedgerEntry.Single,
        names: NameLookups,
        texts: RowTexts,
    ): Face {
        val typeLabel = texts.typeLabel(entry.transaction.type)
        return when {
            // A transfer leg shown on its own (damage, or a future account filter) is still not income or expense.
            entry.transaction.type == TransactionType.TRANSFER -> Face(TRANSFER_GLYPH, null, null, typeLabel)
            entry.lines.size > 1 ->
                Face(GlyphSource.Symbol(PftSymbol.RECEIPT_LONG), null, texts.items(entry.lines.size), typeLabel)
            else -> {
                val category =
                    entry.lines
                        .firstOrNull()
                        ?.categoryId
                        ?.let(names.categories::get)
                if (category == null) {
                    Face(GlyphSource.Symbol(PftSymbol.RECEIPT), null, texts.uncategorised, typeLabel)
                } else {
                    Face(
                        category.iconKey.toGlyphSource(category.name),
                        category.colour.key,
                        category.name,
                        category.name,
                    )
                }
            }
        }
    }

    private fun transfer(
        entry: LedgerEntry.Transfer,
        names: NameLookups,
        texts: RowTexts,
        onClick: (() -> Unit)?,
    ): TransactionRowModel {
        val from = names.accounts[entry.outgoing.accountId] ?: texts.unknown
        val to = names.accounts[entry.incoming.accountId] ?: texts.unknown
        val unverified = entry.outgoing.state == TxnState.UNVERIFIED || entry.incoming.state == TxnState.UNVERIFIED
        return TransactionRowModel(
            title = entry.outgoing.titleOr(texts.typeLabel(TransactionType.TRANSFER)),
            glyph = TRANSFER_GLYPH,
            colourKey = null,
            category = null,
            account = from + TRANSFER_ARROW + to,
            amount = entry.outgoing.amount,
            semantic = MoneySemantic.Transfer,
            needsReview = unverified,
            onClick = onClick,
        )
    }

    /** The money meaning of a transaction's type: an expense is neutral, an income green, a transfer unsigned. */
    fun semanticOf(type: TransactionType): MoneySemantic =
        when (type) {
            TransactionType.EXPENSE -> MoneySemantic.Expense
            TransactionType.INCOME -> MoneySemantic.Income
            TransactionType.TRANSFER -> MoneySemantic.Transfer
        }

    /** The title, or [fallback] when the transaction has none. */
    private fun LedgerTransaction.titleOr(fallback: String): String = title?.takeIf { it.isNotBlank() } ?: fallback

    /**
     * The names of the tags on [lines], each once, by name ignoring case then exactly (a total order, so
     * the chips never depend on a set's iteration order). A tag missing from the lookups is left out.
     */
    private fun tagNames(
        lines: List<TransactionLine>,
        names: NameLookups,
    ): List<String> =
        lines
            .flatMap { it.tagIds }
            .toSet()
            .mapNotNull(names.tags::get)
            .distinct()
            .sortedWith(String.CASE_INSENSITIVE_ORDER.thenBy { it })

    private val TRANSFER_GLYPH = GlyphSource.Symbol(PftSymbol.TRANSFER)
}

/**
 * The id a transaction's detail and edit form are opened with for this entry: the transaction's, or a transfer's
 * outgoing leg's (the detail finds both legs).
 */
internal fun LedgerEntry.routeId(): String =
    when (this) {
        is LedgerEntry.Single -> transaction.meta.id.value
        is LedgerEntry.Transfer -> outgoing.meta.id.value
    }
