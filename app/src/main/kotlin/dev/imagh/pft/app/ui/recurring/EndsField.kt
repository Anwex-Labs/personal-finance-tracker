package dev.imagh.pft.app.ui.recurring

import androidx.annotation.StringRes
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import dev.imagh.pft.R
import dev.imagh.pft.app.ui.common.DateField
import dev.imagh.pft.app.ui.common.SelectField
import dev.imagh.pft.app.ui.theme.PftSymbol

/** The three ways a rule ends, in the order the sheet lists them: an explicit list, never the enum's order. */
internal val ENDS_CHOICES: List<RecurringEnds> =
    listOf(RecurringEnds.NEVER, RecurringEnds.ON_DATE, RecurringEnds.AFTER_COUNT)

/**
 * The "Ends" field (plan ED17, §12 Q13): a field that opens [EndsSheet] to choose Never, On a date or After a number
 * of times, and under it the one input of the choice, "Ends on" (a [DateField]) or "Number of times" (digits). A rule
 * ends by date **or** by count, so only the chosen input is drawn. [openEnds] opens the sheet.
 */
internal fun LazyListScope.endsFields(
    state: RecurringEditUiState,
    actions: RecurringEditActions,
    openEnds: () -> Unit,
) {
    item {
        val label = stringResource(R.string.recurring_ends_label)
        val value = stringResource(endsLabelRes(state.ends))
        SelectField(label, value, "$label, $value", PftSymbol.EXPAND_MORE, openEnds)
    }
    val endsOn = state.endsOn
    if (state.ends == RecurringEnds.ON_DATE && endsOn != null) {
        item {
            DateField(
                stringResource(R.string.recurring_ends_on_label),
                endsOn,
                onDateChange = { actions.onChange(RecurringEditChange.EndsOn(it)) },
                error = state.endsError,
            )
        }
    }
    if (state.ends == RecurringEnds.AFTER_COUNT) {
        item {
            DigitsField(
                stringResource(R.string.recurring_count_label),
                state.count,
                ImeAction.Done,
            ) { actions.onChange(RecurringEditChange.Count(it)) }
        }
    }
}

@StringRes
private fun endsLabelRes(ends: RecurringEnds): Int =
    when (ends) {
        RecurringEnds.NEVER -> R.string.recurring_ends_never
        RecurringEnds.ON_DATE -> R.string.recurring_ends_on_date
        RecurringEnds.AFTER_COUNT -> R.string.recurring_ends_after_count
    }

/** The sheet that asks "when does it end?": [ENDS_CHOICES] as radio rows. */
@Composable
internal fun EndsSheet(
    selected: RecurringEnds,
    onPick: (RecurringEnds) -> Unit,
    onDismiss: () -> Unit,
) {
    RadioChoiceSheet(
        title = stringResource(R.string.recurring_ends_sheet_title),
        choices = ENDS_CHOICES.map { RadioChoice(it, stringResource(endsLabelRes(it))) },
        selected = selected,
        onPick = onPick,
        onDismiss = onDismiss,
    )
}
