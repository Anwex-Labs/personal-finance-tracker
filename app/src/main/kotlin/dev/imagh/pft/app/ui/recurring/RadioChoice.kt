package dev.imagh.pft.app.ui.recurring

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import dev.imagh.pft.app.ui.common.PftBottomSheet
import dev.imagh.pft.app.ui.theme.PftTheme

/**
 * One row of a [RadioChoiceSheet].
 *
 * @property value what choosing the row reports.
 * @property label the row's words.
 */
internal class RadioChoice<T>(
    val value: T,
    val label: String,
)

/**
 * A sheet that asks "which one?": [choices] as single-choice radio rows in one `selectableGroup`, in the order given
 * (never an enum's order), each a 48dp target that speaks its text once. A tap reports the choice once (a later tap
 * while the sheet slides out is ignored) and closes the sheet; dismissing without a choice reports nothing. Named
 * consumers: the "Every" unit and "Ends" sheets of the recurring form (the budget form's period sheet is the same
 * idiom over its own enum).
 *
 * @param title the sheet's heading.
 * @param choices the rows, top to bottom.
 * @param selected the value chosen now.
 * @param onPick called with the tapped choice.
 * @param onDismiss called once when the sheet has closed.
 */
@Composable
internal fun <T> RadioChoiceSheet(
    title: String,
    choices: List<RadioChoice<T>>,
    selected: T,
    onPick: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    PftBottomSheet(title = title, onDismiss = onDismiss) { close ->
        var picked by remember { mutableStateOf(false) }
        Column(
            Modifier
                .selectableGroup()
                .padding(horizontal = PftTheme.spacing.gutter)
                .padding(bottom = PftTheme.spacing.lg),
        ) {
            choices.forEach { choice ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = PftTheme.spacing.huge)
                        .selectable(
                            selected = choice.value == selected,
                            role = Role.RadioButton,
                            onClick = {
                                if (!picked) {
                                    picked = true
                                    onPick(choice.value)
                                    close()
                                }
                            },
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PftTheme.spacing.sm),
                ) {
                    // The row is the control and speaks its text once; the button only draws the state.
                    RadioButton(selected = choice.value == selected, onClick = null)
                    Text(choice.label, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}
