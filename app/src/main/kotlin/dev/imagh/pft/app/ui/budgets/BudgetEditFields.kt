package dev.imagh.pft.app.ui.budgets

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import dev.imagh.pft.R
import dev.imagh.pft.app.ui.common.FieldError
import dev.imagh.pft.app.ui.common.FieldState
import dev.imagh.pft.app.ui.common.PftBottomSheet
import dev.imagh.pft.app.ui.common.message
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.budget.period.PeriodType

/**
 * The five period choices, in the order the sheet offers them (plan BD12): an explicit list, never the enum's order.
 */
internal val PERIOD_CHOICES: List<PeriodType> =
    listOf(PeriodType.WEEKLY, PeriodType.MONTHLY, PeriodType.YEARLY, PeriodType.CUSTOM, PeriodType.NONE)

/** The words of a period type: "Every week", "Every month", "Every year", "Fixed dates", "No end". */
@StringRes
internal fun periodLabelRes(type: PeriodType): Int =
    when (type) {
        PeriodType.WEEKLY -> R.string.budget_period_weekly
        PeriodType.MONTHLY -> R.string.budget_period_monthly
        PeriodType.YEARLY -> R.string.budget_period_yearly
        PeriodType.CUSTOM -> R.string.budget_period_custom
        PeriodType.NONE -> R.string.budget_period_none
    }

/**
 * The sheet that asks "which period?": [PERIOD_CHOICES] as single-choice radio rows in one `selectableGroup`, each a
 * 48dp target that speaks its text once. A tap reports the choice once (a later tap while the sheet slides out is
 * ignored) and closes the sheet; dismissing without a choice reports nothing.
 *
 * @param selected the period chosen now.
 * @param onPick called with the tapped period.
 * @param onDismiss called once when the sheet has closed.
 */
@Composable
internal fun PeriodSheet(
    selected: PeriodType,
    onPick: (PeriodType) -> Unit,
    onDismiss: () -> Unit,
) {
    PftBottomSheet(title = stringResource(R.string.budget_period_sheet_title), onDismiss = onDismiss) { close ->
        var picked by remember { mutableStateOf(false) }
        Column(
            Modifier
                .selectableGroup()
                .padding(horizontal = PftTheme.spacing.gutter)
                .padding(bottom = PftTheme.spacing.lg),
        ) {
            PERIOD_CHOICES.forEach { type ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = PftTheme.spacing.huge)
                        .selectable(
                            selected = type == selected,
                            role = Role.RadioButton,
                            onClick = {
                                if (!picked) {
                                    picked = true
                                    onPick(type)
                                    close()
                                }
                            },
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PftTheme.spacing.sm),
                ) {
                    // The row is the control and speaks its text once; the button only draws the state.
                    RadioButton(selected = type == selected, onClick = null)
                    Text(stringResource(periodLabelRes(type)), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

/**
 * The alert-level field: a whole percent typed with a number keyboard and a "%" suffix. Like every form field it
 * never alters what is typed; a wrong value is reported afterwards ([FieldError.InvalidPercent]).
 */
@Composable
internal fun AlertAtField(
    state: FieldState,
    onTextChange: (String) -> Unit,
) {
    val spacing = PftTheme.spacing
    OutlinedTextField(
        value = state.text,
        onValueChange = onTextChange,
        modifier = Modifier.fillMaxWidth().padding(horizontal = spacing.gutter, vertical = spacing.sm),
        label = { Text(stringResource(R.string.budget_alert_label)) },
        suffix = { Text(stringResource(R.string.budget_alert_suffix)) },
        isError = state.error != null,
        supportingText = { Text(state.error?.message() ?: stringResource(R.string.budget_alert_hint)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
    )
}
