package dev.imagh.pft.app.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import dev.imagh.pft.app.ui.theme.PftTheme

/**
 * The title of one of Home's sections ("Upcoming", "Recent transactions") and, when it has one, its "See all" link at
 * the end of the same line. The title is a heading for TalkBack; the link is a text button, at least 48dp tall, in the
 * ordinary text colour (app text is never the brand colour, digest "Compose UI").
 *
 * @param title the section's name.
 * @param seeAll the link's words ("See all", "See all (4)"), or null to draw no link.
 * @param onSeeAll opens the whole list; called only when [seeAll] is set.
 */
@Composable
internal fun HomeSectionHeader(
    title: String,
    seeAll: String?,
    onSeeAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = PftTheme.spacing
    Row(
        modifier
            .fillMaxWidth()
            .padding(start = spacing.gutter + spacing.xs, end = spacing.gutter, top = spacing.xl),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        Text(
            title,
            Modifier.weight(1f).semantics { heading() },
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.titleSmall,
        )
        if (seeAll != null) {
            val colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)
            TextButton(onSeeAll, colors = colors) { Text(seeAll) }
        }
    }
}
