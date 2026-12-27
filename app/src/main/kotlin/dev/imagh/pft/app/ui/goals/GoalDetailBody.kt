package dev.imagh.pft.app.ui.goals

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import dev.imagh.pft.R
import dev.imagh.pft.app.ui.common.AuditHistoryList
import dev.imagh.pft.app.ui.common.GroupedSection
import dev.imagh.pft.app.ui.common.ProgressMeter
import dev.imagh.pft.app.ui.common.ProgressMeterModel
import dev.imagh.pft.app.ui.common.TransactionRow
import dev.imagh.pft.app.ui.common.TransactionRowModel
import dev.imagh.pft.app.ui.theme.PftMotion
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.rememberReducedMotion
import dev.imagh.pft.app.ui.transactions.SectionHeading
import dev.imagh.pft.app.ui.transactions.historyTexts
import java.time.ZoneId

/**
 * The goal detail's body under the header, as lazy items: how far the goal has got (meter, line, note), then the
 * **Contributions** as [rows] (with "and 2 earlier" after them when there are more), or the words that say how to add
 * one, and last the **History** from [history] (none draws no section), with its times in [zone].
 */
internal fun LazyListScope.goalDetailBody(
    model: GoalDetailModel,
    rows: List<TransactionRowModel>,
    history: GoalHistoryRead?,
    zone: ZoneId,
) {
    item(key = "progress") { Progress(model) }
    item(key = "contributions") { Contributions(model, rows) }
    item(key = "history") { History(history, zone) }
    item(key = "end") { Spacer(Modifier.height(PftTheme.spacing.xl)) }
}

/**
 * How far the goal has got: the meter, the progress line and the note. One merged node, so a screen reader says the
 * meter (which names an unverified share in words) and the lines together, once.
 */
@Composable
private fun Progress(model: GoalDetailModel) {
    val spacing = PftTheme.spacing
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.gutter + spacing.xs, vertical = spacing.md)
            .semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        GoalMeter(model.meter, model.reached)
        Text(model.progress, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium)
        model.note?.let {
            Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/**
 * The goal's meter. For a **reached** goal the fill settles from empty with [PftMotion.bouncy] the first time it is
 * drawn (plan GD12: the one celebration), and is drawn full at once when animations are removed
 * ([PftMotion.reducedMotion]). "First time" is kept in saved state, so neither a recomposition nor a return from a
 * contribution's detail plays it again. What a screen reader hears is the model's label throughout.
 */
@Composable
private fun GoalMeter(
    meter: ProgressMeterModel,
    reached: Boolean,
) {
    val reducedMotion = rememberReducedMotion()
    var celebrated by rememberSaveable { mutableStateOf(false) }
    val play = remember { reached && !celebrated && !reducedMotion }
    val fill = remember { Animatable(if (play) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (reached) celebrated = true
        if (play) fill.animateTo(1f, PftMotion.bouncy)
    }
    ProgressMeter(
        meter.copy(
            verifiedBps = (meter.verifiedBps * fill.value).toInt(),
            unverifiedBps = (meter.unverifiedBps * fill.value).toInt(),
        ),
    )
}

/** The heading over the rows, newest first, with "and 2 earlier" under them; or how to add the first one. */
@Composable
private fun Contributions(
    model: GoalDetailModel,
    rows: List<TransactionRowModel>,
) {
    Column {
        SectionHeading(stringResource(R.string.goal_detail_contributions))
        // Outside a card the words line up with the heading; inside one, with the rows' edge.
        model.empty?.let { Note(it, PftTheme.spacing.gutter + PftTheme.spacing.xs) }
        if (rows.isNotEmpty()) {
            GroupedSection {
                rows.forEach { row -> row { TransactionRow(row) } }
                model.earlier?.let { row { Note(it, PftTheme.spacing.lg) } }
            }
        }
    }
}

/** Plain muted words, [inset] from the sides: the empty section's and "and 2 earlier". Not a control. */
@Composable
private fun Note(
    text: String,
    inset: Dp,
) {
    Text(
        text,
        Modifier.fillMaxWidth().padding(horizontal = inset, vertical = PftTheme.spacing.md),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
    )
}

/** The goal's history, newest first, under its heading, drawn by the shared block; nothing when there is none. */
@Composable
private fun History(
    read: GoalHistoryRead?,
    zone: ZoneId,
) {
    if (read == null) return
    val texts = rememberGoalHistoryTexts(historyTexts(zone).moment)
    val entries = remember(read, texts) { GoalHistoryMapper.toHistory(read.entries, read.names, texts) }
    if (entries.isEmpty()) return
    Column {
        SectionHeading(stringResource(R.string.goal_detail_history))
        AuditHistoryList(entries)
    }
}
