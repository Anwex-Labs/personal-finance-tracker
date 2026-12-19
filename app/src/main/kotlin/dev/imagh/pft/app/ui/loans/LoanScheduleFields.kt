package dev.imagh.pft.app.ui.loans

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import dev.imagh.pft.R
import dev.imagh.pft.app.ui.common.Hint
import dev.imagh.pft.app.ui.common.ProblemLine
import dev.imagh.pft.app.ui.common.SegmentedChoice
import dev.imagh.pft.app.ui.common.rememberDateFormatter
import dev.imagh.pft.app.ui.recurring.MODE_CHOICES
import dev.imagh.pft.app.ui.recurring.modeHintRes
import dev.imagh.pft.app.ui.recurring.modeLabelRes
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.transactions.ValueField
import dev.imagh.pft.recurring.RuleMode

/**
 * The EMI schedule section (slice F6b, plan FD13): the "Track upcoming EMIs" switch and, while it is on, "Pays from",
 * "When due" ("Ask me first" or "Add automatically", the words of a recurring rule) and the live [preview] line. An
 * edited loan's switch is on and cannot be turned off here (its schedule goes with the loan); a loan with no schedule
 * never gets this section (see [LoanEditUiState.scheduleShown]). [openAccounts] opens the "Pays from" sheet.
 */
internal fun LazyListScope.scheduleFields(
    state: LoanEditUiState,
    actions: LoanEditActions,
    openAccounts: () -> Unit,
) {
    item { SectionHeading(stringResource(R.string.loan_schedule_heading)) }
    item {
        TrackSwitch(state.tracking, enabled = !state.editing) { actions.onChange(LoanEditChange.Track(it)) }
    }
    if (!state.tracking) return
    item {
        val unknown = stringResource(R.string.transaction_unknown_account)
        val name = state.accountId?.let { state.accountNames[it] ?: unknown }.orEmpty()
        ValueField(stringResource(R.string.loan_pays_from_label), name, state.accountError, openAccounts)
    }
    item {
        SegmentedChoice(
            caption = stringResource(R.string.recurring_mode_label),
            options = MODE_CHOICES,
            selected = state.mode,
            label = { stringResource(modeLabelRes(it)) },
            onSelect = { actions.onChange(LoanEditChange.Mode(it)) },
        )
        Hint(stringResource(modeHintRes(state.mode)))
    }
    previewLines(state)
}

/** The section's title, a heading for TalkBack. */
@Composable
private fun SectionHeading(text: String) {
    val spacing = PftTheme.spacing
    Text(
        text,
        modifier =
            Modifier
                .padding(horizontal = spacing.gutter)
                .padding(top = spacing.lg, bottom = spacing.xs)
                .semantics { heading() },
        color = MaterialTheme.colorScheme.onSurface,
        style = MaterialTheme.typography.titleSmall,
    )
}

/**
 * "Track upcoming EMIs": one toggle node (role Switch) that says its label and its state once; the whole row is the
 * target, and the switch inside it is drawn only. The row is 48dp high because the switch is 32dp and the row pads 8dp
 * above and below it.
 */
@Composable
private fun TrackSwitch(
    on: Boolean,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    val spacing = PftTheme.spacing
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(value = on, enabled = enabled, role = Role.Switch, onValueChange = onToggle)
            .padding(horizontal = spacing.gutter, vertical = spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.loan_track_label),
            modifier = Modifier.weight(1f),
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.bodyLarge,
        )
        Switch(checked = on, onCheckedChange = null, enabled = enabled)
    }
}

/**
 * What saving does with the schedule, from [LoanEditUiState.preview]: "First EMI to track: Jan 5, 2026" and, when
 * EMIs are already due, how many wait for the user or are added now (an EMI that falls due today says so in its own
 * words, as a recurring rule does). For a loan given its schedule late whose first EMI to track is too long ago, the
 * one fixed sentence that says so ([LoanEditUiState.scheduleTooOld]) takes its place. Nothing else is drawn while
 * the form has no valid schedule to describe.
 */
private fun LazyListScope.previewLines(state: LoanEditUiState) {
    if (state.scheduleTooOld) {
        item { ProblemLine(stringResource(R.string.loan_schedule_too_old)) }
        return
    }
    val preview = state.preview() ?: return
    item {
        val waits = preview.mode == RuleMode.CONFIRM
        val dueToday = preview.pastDue == 1 && preview.firstTracked == state.today
        // One item: the lines are composed, and read, together.
        Column {
            Hint(stringResource(R.string.loan_preview_first, preview.firstTracked.format(rememberDateFormatter())))
            if (preview.pastDue > 0) Hint(dueText(preview.pastDue, waits, dueToday))
        }
    }
}

@Composable
private fun dueText(
    count: Int,
    waits: Boolean,
    dueToday: Boolean,
): String =
    when {
        dueToday ->
            stringResource(if (waits) R.string.recurring_preview_today_wait else R.string.recurring_preview_today_added)
        else -> {
            val plural = if (waits) R.plurals.loan_preview_past_wait else R.plurals.loan_preview_past_added
            pluralStringResource(plural, count, count)
        }
    }
