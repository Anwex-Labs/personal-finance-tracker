package dev.imagh.pft.app.ui.common

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import dev.imagh.pft.R
import dev.imagh.pft.app.ui.nav.sharedContainer
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.money.Paise
import dev.imagh.pft.money.PaiseFormat

/**
 * From this font scale up an amount sits under the text, not beside it: it needs the width. Shared with
 * [EntityListScreen]'s trailing figure.
 */
internal const val STACK_FONT_SCALE = 1.5f

/** What a screen reader pauses on between the parts of a row. */
private const val SPOKEN_SEPARATOR = ", "

/** What the meta line puts between the category and the account. */
private const val META_SEPARATOR = " · "

/**
 * One transaction in a list, as plain data: everything [TransactionRow] shows and can do, already
 * resolved to text by the consumer's mapper. It carries no entity and no logic, so the block never
 * learns what a ledger transaction is.
 *
 * @property title the main line: the payee or the description.
 * @property glyph what the category tile draws.
 * @property colourKey the tile's palette name (`CategoryPalette`); null or unknown gets slate.
 * @property category the category's name, or null for a transfer (it has none).
 * @property account the account's name.
 * @property amount the amount as a magnitude: the direction is [semantic], never the sign.
 * @property semantic [MoneySemantic.Expense], [MoneySemantic.Income] or [MoneySemantic.Transfer].
 * @property needsReview true for an auto-logged entry the user has not confirmed: the row shows a
 *   "Needs review" chip.
 * @property convertedToEmi true for a purchase that was converted to an EMI loan (slice F): the row shows a
 *   "Converted to EMI" chip, or, when [needsReview] already holds the one chip slot, says it in the meta line. The
 *   amount is unchanged; the screens leave the purchase out of their totals.
 * @property tags the names of the tags on the transaction, in the order to show them.
 * @property partOf "of ₹2,000.00": set when [amount] is only the part of the transaction that something (a budget)
 *   counts, so the whole is still visible. It is the last part of the meta line and is spoken once, after the
 *   amount. Null for a row that shows the whole transaction; never blank.
 * @property onClick what tapping the row does, or null for a row that is not tappable.
 * @property sharedKey the shared-element key pairing this row with the screen it opens (its detail), or null for
 *   none; see `sharedContainer`. It is only a name, never shown or spoken.
 * @property date the day the transaction happened ("Dec 5"), for a list that has no day headings (a goal's
 *   contributions): the first part of the meta line, spoken once, after the title. The meta then wraps instead of
 *   being cut, so the account is still read in full. Null (a list grouped by day) leaves the row as it is.
 * @throws IllegalArgumentException if [semantic] is not an expense, an income or a transfer,
 *   [amount] is negative or [partOf] is blank.
 */
@Immutable
data class TransactionRowModel(
    val title: String,
    val glyph: GlyphSource,
    val colourKey: String?,
    val category: String?,
    val account: String,
    val amount: Paise,
    val semantic: MoneySemantic,
    val needsReview: Boolean = false,
    val convertedToEmi: Boolean = false,
    val tags: List<String> = emptyList(),
    val partOf: String? = null,
    val onClick: (() -> Unit)? = null,
    val sharedKey: String? = null,
    val date: String? = null,
) {
    init {
        require(partOf == null || partOf.isNotBlank()) { "a counted-part text is never blank" }
        require(
            semantic == MoneySemantic.Expense || semantic == MoneySemantic.Income || semantic == MoneySemantic.Transfer,
        ) { "a transaction is an expense, an income or a transfer, not $semantic" }
        require(amount.value >= 0) { "a transaction amount is a magnitude; the direction is the semantic" }
    }
}

/**
 * One transaction row (Cobalt plan D3): a decorative category tile, the title, a "category · account"
 * meta line, optional tag chips, the amount (a [MoneyText]: an expense is neutral with a minus, an
 * income green with a plus, a transfer neutral and unsigned) and, for an unconfirmed auto-logged
 * entry, a "Needs review" [StatusChip], or, for a converted purchase, a "Converted to EMI" one. There is **one**
 * chip slot: a row that is both keeps "Needs review" there and says "Converted to EMI" at the end of its meta
 * line. It draws no background of its own: put it in a
 * [GroupedSection] row, which is what [DayGroup] does.
 *
 * Named consumers: Home's recent transactions, the Transactions tab, search results, budget detail,
 * loan detail and goal detail.
 *
 * **Accessibility.** The row is one node. With an [TransactionRowModel.onClick] it is a button, at
 * least 56dp tall, and either way it speaks one description: the title, the date (only on a dated row), the
 * category, the account, the tags, the amount ("Expense, ₹486.00") and the chip(s) once each, in that order. The tile
 * is decorative (`CategoryGlyph(name = null)`): the meta already names the category. Nothing is colour-only: the
 * amount carries its sign and direction, and the review state and every tag are words.
 *
 * **Text fit.** Below a font scale of [STACK_FONT_SCALE] the meta line is one line, cut with an ellipsis
 * if the amount leaves it too little room (a heavier sans made "Income · Everyday" wrap and grow the
 * row, K9), except a row that says "Converted to EMI" in its meta or one that carries a date, which wrap so that
 * those words and the account are always seen;
 * nothing is lost to a screen reader, whose description always carries the whole meta. The
 * title always wraps and never truncates. From [STACK_FONT_SCALE] the amount moves under the tile and
 * the text and takes the row's whole width, and then the meta wraps whole too. Tag chips wrap onto
 * further lines.
 *
 * @param model what to show.
 */
@Composable
fun TransactionRow(
    model: TransactionRowModel,
    modifier: Modifier = Modifier,
) {
    val spacing = PftTheme.spacing
    val stacked = LocalDensity.current.fontScale >= STACK_FONT_SCALE
    val tapped = model.onClick?.let { Modifier.clickable(role = Role.Button, onClick = it) } ?: Modifier
    val spoken = spokenRow(model)
    val frame =
        modifier
            .sharedContainer(model.sharedKey)
            .fillMaxWidth()
            .heightIn(min = spacing.huge + spacing.sm)
            .then(tapped)
            // One node that speaks the whole row. Merging is not enough: MoneyText and StatusChip are merged
            // nodes themselves, and a merged child is not folded into its parent, so TalkBack would stop on them.
            .clearAndSetSemantics { contentDescription = spoken }
            .padding(horizontal = spacing.lg, vertical = spacing.md)
    if (stacked) {
        Column(frame, verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.md)) {
                CategoryGlyph(model.glyph, name = null, colourKey = model.colourKey)
                Column(Modifier.weight(1f)) { RowText(model, singleLineMeta = false) }
            }
            RowEnd(model, Alignment.Start)
        }
    } else {
        Row(
            frame,
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            CategoryGlyph(model.glyph, name = null, colourKey = model.colourKey)
            Column(Modifier.weight(1f)) { RowText(model, singleLineMeta = true) }
            RowEnd(model, Alignment.End)
        }
    }
}

/**
 * What a screen reader says for the row: the title, the date if the row has one, the category, the account, each tag,
 * the amount
 * with its direction ("Expense, ₹486.00"), the counted-part words when there are any, the review chip's
 * words and the converted words, once each, in that order. The converted words are spoken whether they are
 * drawn as the chip or in the meta line: the node speaks them from here alone, never from the drawn text.
 */
@Composable
private fun spokenRow(model: TransactionRowModel): String {
    val review = stringResource(R.string.transaction_needs_review)
    val converted = stringResource(R.string.transaction_converted_to_emi)
    val amount = spokenAmount(model.semantic, model.amount, PaiseFormat.format(model.amount))
    val parts = listOfNotNull(model.title, model.date, model.category, model.account) + model.tags + amount
    val after =
        listOfNotNull(
            model.partOf,
            review.takeIf { model.needsReview },
            converted.takeIf { model.convertedToEmi },
        )
    return (parts + after).joinToString(SPOKEN_SEPARATOR)
}

/** The title, the meta line (one line, ellipsized, when [singleLineMeta]) and the tag chips. */
@Composable
private fun RowText(
    model: TransactionRowModel,
    singleLineMeta: Boolean,
) {
    // Explicit colour: a Surface with a non-theme fill (the island) does not provide a content colour.
    Text(
        model.title,
        color = MaterialTheme.colorScheme.onSurface,
        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
    )
    // "Needs review" holds the one chip slot, so a converted purchase that needs review says so here, in words.
    val inMeta = model.convertedToEmi && model.needsReview
    val converted = stringResource(R.string.transaction_converted_to_emi).takeIf { inMeta }
    Text(
        listOfNotNull(model.date, model.category, model.account, model.partOf, converted)
            .joinToString(META_SEPARATOR),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall,
        // The words in the meta are the only place that says the purchase was converted, so they are never cut.
        maxLines = if (singleLineMeta && !inMeta && model.date == null) 1 else Int.MAX_VALUE,
        overflow = TextOverflow.Ellipsis,
    )
    if (model.tags.isNotEmpty()) TagChips(model.tags, Modifier.padding(top = PftTheme.spacing.xs))
}

/** The amount and, under it, the one chip: "Needs review", else "Converted to EMI". */
@Composable
private fun RowEnd(
    model: TransactionRowModel,
    alignment: Alignment.Horizontal,
) {
    Column(horizontalAlignment = alignment) {
        MoneyText(model.amount, model.semantic)
        if (model.needsReview) {
            StatusChip(
                stringResource(R.string.transaction_needs_review),
                MoneyTone.Warning,
                Modifier.padding(top = PftTheme.spacing.xs),
            )
        } else if (model.convertedToEmi) {
            StatusChip(
                stringResource(R.string.transaction_converted_to_emi),
                MoneyTone.Neutral,
                Modifier.padding(top = PftTheme.spacing.xs),
            )
        }
    }
}

/**
 * [tags] as neutral pills in reading order, as many to a line as fit, the rest on further lines.
 * A plain [Layout] because `FlowRow` is still experimental in the pinned Compose BOM.
 */
@Composable
private fun TagChips(
    tags: List<String>,
    modifier: Modifier = Modifier,
) {
    val gap = PftTheme.spacing.xs
    Layout(content = { tags.forEach { StatusChip(it, MoneyTone.Neutral) } }, modifier) { measurables, constraints ->
        val gapPx = gap.roundToPx()
        val placeables = measurables.map { it.measure(constraints.copy(minWidth = 0, minHeight = 0)) }
        var x = 0
        var y = 0
        var lineHeight = 0
        var widest = 0
        val offsets =
            placeables.map { placeable ->
                if (x > 0 && x + placeable.width > constraints.maxWidth) {
                    x = 0
                    y += lineHeight + gapPx
                    lineHeight = 0
                }
                val offset = IntOffset(x, y)
                x += placeable.width + gapPx
                widest = maxOf(widest, offset.x + placeable.width)
                lineHeight = maxOf(lineHeight, placeable.height)
                offset
            }
        layout(constraints.constrainWidth(widest), constraints.constrainHeight(y + lineHeight)) {
            placeables.forEachIndexed { index, placeable -> placeable.place(offsets[index]) }
        }
    }
}
