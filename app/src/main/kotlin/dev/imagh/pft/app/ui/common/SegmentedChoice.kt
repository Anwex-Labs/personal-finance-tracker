package dev.imagh.pft.app.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import dev.imagh.pft.app.ui.theme.PftTheme

/**
 * A caption over a single-choice segmented row of [options] (the app's idiom for a short either-or choice),
 * equal-height so a label that wraps at a large font scale does not make the others uneven. Named consumers: the
 * budget form (counting, scope) and the recurring form (kind, when due).
 *
 * @param caption the control's name.
 * @param options the choices in the order drawn.
 * @param selected the chosen one.
 * @param label the words of a choice.
 * @param onSelect called with the tapped choice.
 */
@Composable
internal fun <T> SegmentedChoice(
    caption: String,
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
) {
    val spacing = PftTheme.spacing
    Column(Modifier.fillMaxWidth().padding(horizontal = spacing.gutter, vertical = spacing.sm)) {
        Text(
            caption,
            modifier = Modifier.padding(bottom = spacing.sm),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelLarge,
        )
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            options.forEachIndexed { index, option ->
                SegmentedButton(
                    selected = option == selected,
                    onClick = { onSelect(option) },
                    modifier = Modifier.fillMaxHeight(),
                    shape = SegmentedButtonDefaults.itemShape(index, options.size),
                    icon = {},
                ) {
                    Text(label(option), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
