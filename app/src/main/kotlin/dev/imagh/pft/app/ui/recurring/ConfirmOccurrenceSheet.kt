package dev.imagh.pft.app.ui.recurring

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import dev.imagh.pft.R
import dev.imagh.pft.app.ui.common.AmountField
import dev.imagh.pft.app.ui.common.DateField
import dev.imagh.pft.app.ui.common.PftBottomSheet
import dev.imagh.pft.app.ui.theme.PftSymbol
import dev.imagh.pft.app.ui.theme.PftTheme
import java.time.LocalDate

/** The icon beside a blocked date's reason, at the size of body text. */
private val NOTICE_ICON_SIZE = 20.dp

/** The least height of a button in the sheet and the rule detail: the 48dp touch target (M3's button is 40dp). */
internal val BUTTON_MIN_HEIGHT = 48.dp

/**
 * The confirm sheet of a waiting date (slice E E4b, plan ED15): a [PftBottomSheet] titled with the rule's name, under
 * it when the date fell due, a prefilled **Amount** and **Date** the user may change (a variable bill is
 * confirmed at what it really was), then **Skip** and **Confirm**. The sheet is the confirmation, so Skip asks
 * nothing more. Nothing is written until a button is tapped; Back, the scrim and a swipe only close it.
 *
 * A date that cannot be added as it stands ([ConfirmSheetState.canConfirm] false: its account was archived, say)
 * shows "Couldn't add automatically: <reason>" (from fixed strings, [RecurringRowMapper.blockedMessage]; never a name,
 * an amount or an id) and **Edit rule** in place of Confirm; Skip stays, because declining a date needs none of the
 * rule's records. Edit rule is drawn only when [RecurringActions.editRule] is set.
 *
 * While a confirm or skip is in flight ([ConfirmSheetState.working]) both buttons are disabled; the ViewModel also
 * ignores a second tap. Each button is at least 48dp tall. The content scrolls, so large text and the keyboard never
 * hide a button.
 *
 * Its consumers are the Recurring screen, Home's Upcoming section (E4f) and the rule detail (E4d). Held entirely in
 * [sheet] (the ViewModel's state), so it survives rotation.
 *
 * @param sheet what to show.
 * @param today the current day, which words the due date ("Due 1 Dec", with the year when it is not this year).
 * @param actions what the fields and buttons do; the sheet uses [RecurringActions.changeSheet],
 *   [RecurringActions.dismissSheet], [RecurringActions.confirm], [RecurringActions.skip] and
 *   [RecurringActions.editRule].
 * @param failure a fixed "Couldn't ... Try again." message for an action that failed, shown above the buttons (a
 *   snackbar of the screen behind would be hidden by the sheet), or null. What was typed stays.
 */
@Composable
internal fun ConfirmOccurrenceSheet(
    sheet: ConfirmSheetState,
    today: LocalDate,
    actions: RecurringActions,
    modifier: Modifier = Modifier,
    failure: String? = null,
) {
    val texts = rememberRecurringTexts()
    val spacing = PftTheme.spacing
    PftBottomSheet(title = sheet.name, onDismiss = actions.dismissSheet, modifier = modifier) { _ ->
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = spacing.lg)) {
            Text(
                texts.schedule.due(texts.schedule.date(sheet.dueDate, today)),
                Modifier.padding(horizontal = spacing.gutter),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
            if (!sheet.canConfirm) {
                Notice(RecurringRowMapper.blockedMessage(sheet.reasons, texts))
            }
            AmountField(
                label = stringResource(R.string.recurring_sheet_amount),
                state = sheet.amount,
                onTextChange = { actions.changeSheet(SheetChange.Amount(it)) },
                imeAction = ImeAction.Done,
            )
            DateField(
                label = stringResource(R.string.recurring_sheet_date),
                date = sheet.occurredOn,
                onDateChange = { actions.changeSheet(SheetChange.Day(it)) },
            )
            if (failure != null) Notice(failure)
            SheetButtons(sheet, actions)
        }
    }
}

/**
 * A fixed sentence a screen has to say (why a date cannot be added, that an action failed, or what a rule needs
 * attention for): a warning symbol (decorative) and the words in the error colour, announced when they appear. Used by
 * the sheet and the rule detail.
 */
@Composable
internal fun Notice(message: String) {
    val spacing = PftTheme.spacing
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.gutter, vertical = spacing.md)
            .semantics { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            painterResource(PftSymbol.WARNING.res),
            contentDescription = null,
            modifier = Modifier.size(NOTICE_ICON_SIZE),
            tint = MaterialTheme.colorScheme.error,
        )
        Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
    }
}

/** Skip, and Confirm (or Edit rule for a blocked date), side by side; every button is off while [sheet] is working. */
@Composable
private fun SheetButtons(
    sheet: ConfirmSheetState,
    actions: RecurringActions,
) {
    val spacing = PftTheme.spacing
    val edit = actions.editRule
    val enabled = !sheet.working
    val buttonModifier = Modifier.heightIn(min = BUTTON_MIN_HEIGHT)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = spacing.gutter, vertical = spacing.sm),
        horizontalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        OutlinedButton(actions.skip, buttonModifier.weight(1f), enabled = enabled) {
            Text(stringResource(R.string.recurring_skip))
        }
        if (sheet.canConfirm) {
            Button(actions.confirm, buttonModifier.weight(1f), enabled = enabled) {
                Text(stringResource(R.string.recurring_confirm))
            }
        } else if (edit != null) {
            Button({ edit(sheet.editTarget) }, buttonModifier.weight(1f), enabled = enabled) {
                Text(stringResource(R.string.recurring_edit_rule))
            }
        }
    }
}
