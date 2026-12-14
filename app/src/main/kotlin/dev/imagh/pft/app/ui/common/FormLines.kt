package dev.imagh.pft.app.ui.common

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import dev.imagh.pft.app.ui.theme.PftTheme

/** A one-line explanation under a control, in the secondary text colour. */
@Composable
internal fun Hint(text: String) {
    val spacing = PftTheme.spacing
    Text(
        text,
        modifier = Modifier.padding(horizontal = spacing.gutter).padding(bottom = spacing.sm),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall,
    )
}

/** A form-level problem line (a refused scope, a failed save): the error colour, announced when it appears. */
@Composable
internal fun ProblemLine(text: String) {
    val spacing = PftTheme.spacing
    Text(
        text,
        modifier =
            Modifier
                .padding(horizontal = spacing.gutter, vertical = spacing.sm)
                .semantics { liveRegion = LiveRegionMode.Polite },
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodyMedium,
    )
}
