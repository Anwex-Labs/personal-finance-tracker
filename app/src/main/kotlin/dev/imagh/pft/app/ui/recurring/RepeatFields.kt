package dev.imagh.pft.app.ui.recurring

import androidx.annotation.PluralsRes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import dev.imagh.pft.R
import dev.imagh.pft.app.ui.common.DateField
import dev.imagh.pft.app.ui.common.FieldState
import dev.imagh.pft.app.ui.common.SelectField
import dev.imagh.pft.app.ui.common.message
import dev.imagh.pft.app.ui.theme.PftSymbol
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.recurring.schedule.Frequency

/** The units "Every" offers, in the order the sheet lists them: an explicit list, never the enum's order. */
internal val UNIT_CHOICES: List<Frequency> =
    listOf(Frequency.DAILY, Frequency.WEEKLY, Frequency.MONTHLY, Frequency.YEARLY)

/** The plural used when "Every" is not a number yet: the unit then reads as the general ("days"). */
private const val UNIT_PLURAL_COUNT = 2

/**
 * The create-only schedule fields (plan ED17): the "Every" number (ASCII digits), its unit (a field that opens
 * [UnitSheet]) and the first due date. [openUnit] opens the unit sheet.
 */
internal fun LazyListScope.repeatFields(
    state: RecurringEditUiState,
    actions: RecurringEditActions,
    openUnit: () -> Unit,
) {
    item {
        DigitsField(
            stringResource(R.string.recurring_every_label),
            state.every,
        ) { actions.onChange(RecurringEditChange.Every(it)) }
    }
    item {
        val label = stringResource(R.string.recurring_unit_label)
        val value =
            unitLabel(
                state.frequency,
                state.every.text
                    .trim()
                    .toIntOrNull() ?: UNIT_PLURAL_COUNT,
            )
        SelectField(label, value, "$label, $value", PftSymbol.EXPAND_MORE, openUnit)
    }
    state.startsOn?.let { start ->
        item {
            DateField(
                stringResource(R.string.recurring_starts_label),
                start,
                onDateChange = { actions.onChange(RecurringEditChange.Starts(it)) },
                error = state.startsError,
            )
        }
    }
}

/** The unit's word for [count] of them: "day" for 1, "days" for any other number. */
@Composable
internal fun unitLabel(
    frequency: Frequency,
    count: Int,
): String = pluralStringResource(unitPlural(frequency), count)

@PluralsRes
private fun unitPlural(frequency: Frequency): Int =
    when (frequency) {
        Frequency.DAILY -> R.plurals.recurring_unit_day
        Frequency.WEEKLY -> R.plurals.recurring_unit_week
        Frequency.MONTHLY -> R.plurals.recurring_unit_month
        Frequency.YEARLY -> R.plurals.recurring_unit_year
    }

/** The sheet that asks "which unit?": [UNIT_CHOICES] as radio rows, worded for [count] (the typed "Every"). */
@Composable
internal fun UnitSheet(
    selected: Frequency,
    count: Int,
    onPick: (Frequency) -> Unit,
    onDismiss: () -> Unit,
) {
    RadioChoiceSheet(
        title = stringResource(R.string.recurring_unit_sheet_title),
        choices = UNIT_CHOICES.map { RadioChoice(it, unitLabel(it, count)) },
        selected = selected,
        onPick = onPick,
        onDismiss = onDismiss,
    )
}

/**
 * A whole-number field typed with a number keyboard ("Every", the count). Like every form field it never alters
 * what is typed (a hidden character is refused afterwards, [FieldState.error]); the keyboard does not decide what is
 * a digit, the check does.
 */
@Composable
internal fun DigitsField(
    label: String,
    state: FieldState,
    imeAction: ImeAction = ImeAction.Next,
    onTextChange: (String) -> Unit,
) {
    val spacing = PftTheme.spacing
    OutlinedTextField(
        value = state.text,
        onValueChange = onTextChange,
        modifier = Modifier.fillMaxWidth().padding(horizontal = spacing.gutter, vertical = spacing.sm),
        label = { Text(label) },
        isError = state.error != null,
        supportingText = state.error?.let { error -> { Text(error.message()) } },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = imeAction),
    )
}
