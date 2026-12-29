package dev.imagh.pft.app.ui.diagnostics

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.imagh.pft.R
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.recurring.CatchUpRun
import dev.imagh.pft.app.security.AppLock
import dev.imagh.pft.app.ui.common.CollapsingHeaderScaffold
import dev.imagh.pft.app.ui.common.GroupedSection
import dev.imagh.pft.app.ui.common.GroupedSectionDefaults
import dev.imagh.pft.app.ui.common.HeaderIconButton
import dev.imagh.pft.app.ui.common.STACK_FONT_SCALE
import dev.imagh.pft.app.ui.theme.PftSymbol
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.transactions.SectionHeading
import kotlinx.coroutines.flow.StateFlow
import java.time.Clock
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val WARNING_ICON_SIZE = 18.dp

/**
 * The diagnostics screen (slice H2c, plan HD9), a pushed screen with a Back arrow: one titled island per group of
 * label-and-value rows, then Refresh. It shows **only what [DiagnosticsUiState] carries**, which is numbers,
 * versions and the app's own fixed words (SEC-5).
 *
 * - [DiagnosticsUiState.Loading] draws the header only.
 * - [DiagnosticsUiState.Failed] says, in fixed words that are announced, that it could not read, and keeps Refresh.
 *
 * Each row is one node for a screen reader, label first, and cannot be tapped. A value that says something is wrong
 * is marked by a symbol spoken as "Warning", bold text and the warning colour, so no meaning rests on colour. The
 * value sits at the end of its row and wraps there; from a font scale of [STACK_FONT_SCALE] it goes under its label.
 *
 * @param state what was read.
 * @param time writes the time of the last recurring check, in the user's zone and clock style.
 * @param back pops to where the screen was opened from (Settings).
 * @param onRefresh reads again.
 */
@Composable
internal fun DiagnosticsScreen(
    state: DiagnosticsUiState,
    time: DateTimeFormatter,
    back: () -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val backLabel = stringResource(R.string.form_back)
    CollapsingHeaderScaffold(
        title = stringResource(R.string.settings_diagnostics),
        modifier = modifier,
        actions = { HeaderIconButton(PftSymbol.BACK, backLabel, back) },
    ) {
        when (state) {
            DiagnosticsUiState.Loading -> Unit
            is DiagnosticsUiState.Shown -> {
                state.groups.forEach { group -> item { Group(group, time) } }
                item { RefreshButton(onRefresh) }
            }
            DiagnosticsUiState.Failed -> {
                item { ReadFailedMessage() }
                item { RefreshButton(onRefresh) }
            }
        }
    }
}

/**
 * The screen wired to its [DiagnosticsViewModel]: the only place that touches the ViewModel, the reads and the
 * phone's clock style. The ViewModel belongs to the destination, so it reads when the screen is opened and on
 * Refresh.
 *
 * @param services the open object graph the reads go through.
 * @param lock the process's app lock.
 * @param lastRun how the latest foreground catch-up ended.
 * @param clock gives the clock whose zone the check's time is written in.
 * @param back pops to where the screen was opened from.
 */
@Composable
internal fun DiagnosticsRoute(
    services: AppServices,
    lock: AppLock,
    lastRun: StateFlow<CatchUpRun?>,
    clock: () -> Clock,
    back: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // The application's context: the ViewModel outlives the activity across a configuration change.
    val context = LocalContext.current.applicationContext
    val factory =
        remember(services, lock, lastRun) {
            DiagnosticsViewModel.factory(DiagnosticsReads(services, services.database, context, lock, lastRun))
        }
    val viewModel: DiagnosticsViewModel = viewModel(factory = factory)
    val state by viewModel.state.collectAsStateWithLifecycle()
    DiagnosticsScreen(state, checkTimeFormatter(clock().zone), back, viewModel::refresh, modifier)
}

/** A time of day as this phone writes it: its locale, and its 12 or 24 hour setting, in [zone]. */
@Composable
private fun checkTimeFormatter(zone: ZoneId): DateTimeFormatter {
    val locale = LocalConfiguration.current.locales[0]
    val skeleton = if (DateFormat.is24HourFormat(LocalContext.current)) "Hm" else "hm"
    return remember(locale, skeleton, zone) {
        DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale).withZone(zone)
    }
}

/** A group's heading and its island of rows. */
@Composable
private fun Group(
    group: DiagnosticsGroup,
    time: DateTimeFormatter,
) {
    val resources = LocalContext.current.resources
    SectionHeading(stringResource(group.title))
    GroupedSection {
        group.rows.forEach { item ->
            row { ValueRow(stringResource(item.label), item.value.text(resources, time), item.warning) }
        }
    }
}

/** One label and its value: information only, one node. */
@Composable
private fun ValueRow(
    label: String,
    value: String,
    warning: Boolean,
) {
    val spacing = PftTheme.spacing
    val stacked = LocalDensity.current.fontScale >= STACK_FONT_SCALE
    ListItem(
        headlineContent = {
            if (stacked) {
                Text(label)
            } else {
                // The label takes its own width first and the value wraps in what is left.
                Row(
                    horizontalArrangement = Arrangement.spacedBy(spacing.md),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(label)
                    Value(value, warning, Alignment.End, Modifier.weight(1f))
                }
            }
        },
        supportingContent =
            if (stacked) {
                { Value(value, warning, Alignment.Start, Modifier.fillMaxWidth()) }
            } else {
                null
            },
        colors = GroupedSectionDefaults.listItemColors(),
    )
}

/** A value, muted; a warning is the symbol, then the words in bold, both in the warning colour. */
@Composable
private fun Value(
    value: String,
    warning: Boolean,
    alignment: Alignment.Horizontal,
    modifier: Modifier = Modifier,
) {
    val colour = if (warning) PftTheme.money.warning else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(PftTheme.spacing.xs, alignment),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (warning) {
            Icon(
                painterResource(PftSymbol.WARNING.res),
                contentDescription = stringResource(R.string.diagnostics_warning),
                modifier = Modifier.size(WARNING_ICON_SIZE),
                tint = colour,
            )
        }
        Text(
            value,
            Modifier.weight(1f, fill = false),
            color = colour,
            fontWeight = if (warning) FontWeight.Bold else null,
            textAlign = if (alignment == Alignment.End) TextAlign.End else TextAlign.Start,
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

/** The fixed words for a read that failed, announced when they appear. Nothing about the failure is said (SEC-5). */
@Composable
private fun ReadFailedMessage() {
    Text(
        stringResource(R.string.diagnostics_read_failed),
        modifier =
            Modifier
                .padding(horizontal = PftTheme.spacing.gutter, vertical = PftTheme.spacing.sm)
                .semantics { liveRegion = LiveRegionMode.Polite },
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodyMedium,
    )
}

/** Refresh, across the screen. */
@Composable
private fun RefreshButton(onRefresh: () -> Unit) {
    val spacing = PftTheme.spacing
    OutlinedButton(
        onClick = onRefresh,
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(start = spacing.gutter, end = spacing.gutter, top = spacing.xl, bottom = spacing.lg)
                .heightIn(min = spacing.huge + spacing.sm),
    ) {
        Text(stringResource(R.string.diagnostics_refresh))
    }
}
