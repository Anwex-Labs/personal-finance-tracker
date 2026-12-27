package dev.imagh.pft.app.ui.common

import androidx.compose.runtime.Immutable
import dev.imagh.pft.money.Paise

/**
 * The badge at the start of an [EntityRow]: what a `CategoryGlyph` draws.
 *
 * @property source a registry symbol, an emoji or a letter.
 * @property colourKey the palette name (`CategoryPalette`); null or unknown gets slate.
 * @property label what TalkBack speaks for the badge, separate from the row's title so a screen reader
 *   does not say it twice. Null makes the badge decorative (nothing is spoken for it), for a row whose
 *   text already says all there is to say: a category (its title) and an account (its supporting line
 *   starts with the type).
 */
@Immutable
data class RowGlyph(
    val source: GlyphSource,
    val colourKey: String?,
    val label: String?,
)

/**
 * A money figure at the end of an [EntityRow]: what `MoneyText` draws.
 *
 * @property amount the figure; a magnitude, except for a [MoneySemantic.Balance], which may be negative.
 * @property semantic what the figure means, which decides its sign, colour and spoken word.
 * @property caption an optional few words under the figure ("left to pay"), or null (the default) for none, which
 *   draws exactly what the figure alone drew, so every other list and golden is unchanged. It is visible text and
 *   **replaces the spoken word** of [semantic]: the row says "left to pay, ₹51,00,000.00", not "Balance, ..." and
 *   the caption again.
 */
@Immutable
data class RowAmount(
    val amount: Paise,
    val semantic: MoneySemantic,
    val caption: String? = null,
)

/**
 * A short status in words beside an [EntityRow]'s title: what a `StatusChip` draws.
 *
 * @property label the status in words ("Alert reached", "Over"); never blank, because colour alone is not a cue.
 * @property tone the colour family of the pill.
 */
@Immutable
data class RowBadge(
    val label: String,
    val tone: MoneyTone,
) {
    init {
        require(label.isNotBlank()) { "a row badge needs a label: colour alone is not a cue" }
    }
}

/**
 * One row of an `EntityListScreen`, as plain data: everything the row shows and can do, already
 * resolved to text by the consumer's mapper (`AccountRowMapper`). It carries no entity and no logic,
 * so the list block never learns what an account, a category or a tag is.
 *
 * @property key a stable identity for the row (the entity id as text); keeps a row's own state (an
 *   open menu) with its entity when the list reorders.
 * @property title the main line.
 * @property supporting an optional second line.
 * @property glyph an optional leading badge.
 * @property indent true for a child row (a sub-category): inset from the start by one spacing step.
 * @property onClick what tapping the row does, or null for a row that is not tappable.
 * @property actions the entries of the row's overflow menu, in order; empty means no overflow button.
 * @property trailing an optional money figure at the end of the row, before the overflow button; null (the
 *   default) draws none, so every other list is unchanged.
 * @property progress an optional [ProgressMeterModel], drawn as the last thing in the text column, under the
 *   supporting line (and under the figure when that stacks below it at large text); null (the default) draws none, so
 *   every other list and golden is unchanged. The bar is decorative: its [ProgressMeterModel.label] is spoken once
 *   with the row, so the row's own text must not repeat it.
 * @property badge an optional [RowBadge] pill beside the title (a budget's "Alert reached" or "Over"); when the title
 *   and the pill do not both fit on the line it sits under the title, so it never squeezes it. Null (the default)
 *   draws none, so every other list and golden is unchanged. It is visible text and is spoken with the row.
 * @property progressNote an optional line of words drawn under the [progress] meter (a budget's "₹3,600.00
 *   unverified"); null (the default) draws none. It is visible text, spoken with the row, so the meter's own label
 *   must not repeat it.
 * @property trailingText an optional short figure that is **not money** (a goal's "55%"), at the end of the title's
 *   line; null (the default) draws none, so every other list and golden is unchanged. It is visible text, spoken with
 *   the row. No row has both this and [trailing].
 */
@Immutable
data class EntityRow(
    val key: String,
    val title: String,
    val supporting: String? = null,
    val glyph: RowGlyph? = null,
    val indent: Boolean = false,
    val onClick: (() -> Unit)? = null,
    val actions: List<RowAction> = emptyList(),
    val trailing: RowAmount? = null,
    val progress: ProgressMeterModel? = null,
    val badge: RowBadge? = null,
    val progressNote: String? = null,
    val trailingText: String? = null,
)
