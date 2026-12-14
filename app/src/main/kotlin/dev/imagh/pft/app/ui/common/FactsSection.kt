package dev.imagh.pft.app.ui.common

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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import dev.imagh.pft.app.ui.theme.PftTheme

/**
 * A detail screen's facts as one grouped island of label-and-value rows. Each row is one merged node spoken as
 * "label, value". Below a font scale of [STACK_FONT_SCALE] the value sits at the end of the row; from it the value
 * goes under its label, so a long value ("No end, since 1 Dec 2026") is never squeezed.
 *
 * Named consumers: the budget detail (period, covers, alert level, pace) and the recurring rule detail (repeats,
 * first due, ends, account, category, tags).
 *
 * @param facts each fact as its label paired with its value, in the order they are drawn.
 */
@Composable
internal fun FactsSection(facts: List<Pair<String, String>>) {
    GroupedSection { facts.forEach { (label, value) -> row { FactRow(label, value) } } }
}

@Composable
private fun FactRow(
    label: String,
    value: String,
) {
    val spacing = PftTheme.spacing
    val stacked = LocalDensity.current.fontScale >= STACK_FONT_SCALE
    val modifier =
        Modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.lg, vertical = spacing.md)
            .semantics(mergeDescendants = true) {}
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val valueColor = MaterialTheme.colorScheme.onSurface
    if (stacked) {
        Column(modifier) {
            Text(label, color = labelColor, style = MaterialTheme.typography.bodySmall)
            Text(value, color = valueColor, style = MaterialTheme.typography.bodyLarge)
        }
    } else {
        Row(
            modifier,
            horizontalArrangement = Arrangement.spacedBy(spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, color = labelColor, style = MaterialTheme.typography.bodyMedium)
            Text(
                value,
                Modifier.weight(1f),
                color = valueColor,
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.End,
            )
        }
    }
}
