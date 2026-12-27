package dev.imagh.pft.app.ui.goals

import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import dev.imagh.pft.R
import dev.imagh.pft.app.ui.common.CategoryGlyph
import dev.imagh.pft.app.ui.common.EmptyState
import dev.imagh.pft.app.ui.common.GroupedSectionDefaults
import dev.imagh.pft.app.ui.common.PftBottomSheet
import dev.imagh.pft.app.ui.recurring.RecurringRowMapper
import dev.imagh.pft.app.ui.transactions.GoalChoice
import dev.imagh.pft.money.PaiseFormat

/**
 * The sheet that asks "which goal?" on a transaction's detail (slice G6b, plan GD12). It is built on [PftBottomSheet]
 * and holds no state of its own beyond "already answered": it draws the [choices] it is given, in the order given
 * (core's: name ignoring case), and reports what happened. **Business rules are not here**: which goals are active,
 * and whether the transaction may count towards one, are the ViewModel's and core's.
 *
 * - **Rows.** Each goal is one button row with the Goals list's silent tile ([GoalRowMapper.GLYPH]), its name and
 *   "₹10,000.00 of ₹5,00,000.00", with "· Reached" in words when its target is met. Nothing is selected (there is no
 *   current choice), so the rows are plain buttons.
 * - **Empty.** With no active goal the sheet says "No goals yet" and offers **New goal**.
 * - **Answering.** One tap, on a goal or on New goal, calls [onPick] or [onNewGoal] once and slides the sheet out,
 *   then [onDismiss]; taps while it slides out are ignored, so a double tap cannot pick two goals.
 * - **Dismissing without picking** (Back, the scrim, a swipe down) calls [onDismiss] only.
 *
 * The consumer shows it with `if (open) GoalPickerSheet(...)` and closes it in [onDismiss]. It logs nothing: a goal's
 * name and amounts are never logged.
 *
 * @param choices the active goals to offer.
 * @param onPick called with the tapped goal's id.
 * @param onNewGoal called when New goal is tapped.
 * @param onDismiss called once when the sheet has closed, whether or not something was picked.
 */
@Composable
internal fun GoalPickerSheet(
    choices: List<GoalChoice>,
    onPick: (String) -> Unit,
    onNewGoal: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val title = stringResource(R.string.transaction_goal_add)
    PftBottomSheet(title = title, onDismiss = onDismiss, modifier = modifier) { close ->
        var answered by remember { mutableStateOf(false) }
        // The first tap wins: the sheet takes a moment to slide out and a second tap must not answer again.
        val once: (() -> Unit) -> () -> Unit = { action ->
            {
                if (!answered) {
                    answered = true
                    action()
                    close()
                }
            }
        }
        LazyColumn {
            if (choices.isEmpty()) {
                item(key = "empty") {
                    EmptyState(
                        stringResource(R.string.goals_empty),
                        actionLabel = stringResource(R.string.goal_new_title),
                        onAction = once(onNewGoal),
                    )
                }
            } else {
                items(choices, key = { it.id }) { goal -> GoalRow(goal, once { onPick(goal.id) }) }
            }
        }
    }
}

/** One active goal: the silent tile, then its name over what it has saved, a button at least as tall as a list item. */
@Composable
private fun GoalRow(
    goal: GoalChoice,
    onClick: () -> Unit,
) {
    val savedOf =
        stringResource(R.string.goals_saved_of, PaiseFormat.format(goal.saved), PaiseFormat.format(goal.target))
    val reached = stringResource(R.string.goals_reached).takeIf { goal.reached }
    ListItem(
        headlineContent = { Text(goal.name) },
        leadingContent = {
            with(GoalRowMapper.GLYPH) { CategoryGlyph(source, name = label, colourKey = colourKey) }
        },
        modifier = Modifier.clickable(role = Role.Button, onClick = onClick),
        supportingContent = { Text(listOfNotNull(savedOf, reached).joinToString(RecurringRowMapper.SEPARATOR)) },
        colors = GroupedSectionDefaults.listItemColors(),
    )
}
