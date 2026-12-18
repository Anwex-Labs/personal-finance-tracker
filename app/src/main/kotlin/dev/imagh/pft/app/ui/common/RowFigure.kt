package dev.imagh.pft.app.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import dev.imagh.pft.money.PaiseFormat

/**
 * The money figure of an [EntityRow] ([RowAmount]): a plain [MoneyText] when it has no caption (exactly what the row
 * drew before captions existed, so no other list or golden moves), else the [MoneyText] with the caption under it.
 *
 * The captioned figure is **one node** that speaks the caption where [MoneyText] would speak its word ("left to
 * pay, ₹51,00,000.00", not "Balance, ..."), with the sign when the figure is negative. The figure and the caption
 * inside it are then silent on their own, so the amount and the words are each said once.
 *
 * @param figure what to draw.
 * @param horizontalAlignment where the caption sits under the figure: the end beside a title, the start when the
 *   figure is stacked under the supporting line.
 */
@Composable
internal fun RowFigure(
    figure: RowAmount,
    horizontalAlignment: Alignment.Horizontal,
    modifier: Modifier = Modifier,
) {
    val caption = figure.caption
    if (caption == null) {
        MoneyText(figure.amount, figure.semantic, modifier)
        return
    }
    val spoken = "$caption, ${moneySign(figure.semantic, figure.amount)}${PaiseFormat.format(figure.amount)}"
    Column(
        modifier.clearAndSetSemantics { contentDescription = spoken },
        horizontalAlignment = horizontalAlignment,
    ) {
        MoneyText(figure.amount, figure.semantic)
        Text(
            caption,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelMedium,
        )
    }
}
