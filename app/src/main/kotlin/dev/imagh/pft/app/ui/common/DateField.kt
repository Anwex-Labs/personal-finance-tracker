package dev.imagh.pft.app.ui.common

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import dev.imagh.pft.R
import dev.imagh.pft.app.ui.theme.PftSymbol
import dev.imagh.pft.app.ui.theme.PftTheme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** The date skeleton the app shows a day in ("Nov 15, 2026"), turned into the locale's own pattern. */
private const val DATE_SKELETON = "yMMMd"

/**
 * This date as the M3 date picker counts it: **midnight UTC of that day**, whatever the device zone. The
 * picker reads and writes its selection as UTC milliseconds, so using the device zone here would open the
 * dialog on the wrong day (and return the wrong one) wherever the zone is not UTC.
 */
internal fun LocalDate.toPickerMillis(): Long = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

/** The day the M3 date picker's [this] milliseconds are in, read as UTC (see [toPickerMillis]). */
internal fun Long.toPickerDate(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()

/** The locale's short date format ("Nov 15, 2026"), rebuilt when the locale changes. */
@Composable
internal fun rememberDateFormatter(): DateTimeFormatter {
    val locale = LocalConfiguration.current.locales[0]
    return remember(locale) {
        DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, DATE_SKELETON), locale)
    }
}

/**
 * A form field that shows a date and opens the M3 date picker in a dialog when tapped. A new shared block
 * (slice C D8); named consumers: the transaction form, the budget anchor, a recurring start date and a loan's first
 * EMI date. A date that may be left out is [OptionalDateField]; both share the one dialog below.
 *
 * - **A date, not an instant.** [date] is a calendar day with no zone; the picker's UTC-midnight convention
 *   is converted on the way in and out ([toPickerMillis], [toPickerDate]), so the day shown, the day the
 *   dialog opens on and the day reported back are always the same in any device zone. What time of day an
 *   entry has is the caller's decision.
 * - **Choosing.** OK reports the picked day through [onDateChange] once and closes the dialog; Cancel, Back
 *   or a tap outside closes it and reports nothing. OK with no day selected (the user cleared it) reports
 *   nothing.
 * - **TalkBack.** One button that says the label and the date together (see [SelectField]); the dialog is
 *   the platform's picker. The field is a 48dp target at least.
 * - **Logging.** Nothing: a date is user data.
 *
 * @param label the field's name, for example "Date".
 * @param date the chosen day.
 * @param onDateChange called with the day the user picked and confirmed.
 * @param error why the current date is refused (an end before its start), shown under the field and exposed to
 *   TalkBack as the field's error; null for none.
 */
@Composable
fun DateField(
    label: String,
    date: LocalDate,
    onDateChange: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
    error: FieldError? = null,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val shown = date.format(rememberDateFormatter())
    SelectField(
        label = label,
        value = shown,
        spoken = "$label, $shown",
        trailing = PftSymbol.CALENDAR,
        onClick = { open = true },
        modifier = modifier,
        error = error,
    )
    if (open) {
        DatePickerPopup(selected = date, opensOn = date, onPick = onDateChange) { open = false }
    }
}

/**
 * The words an [OptionalDateField] needs from its screen (a shared block holds no user-facing text).
 *
 * @property empty what the field shows with no date ("Not set").
 * @property clear what a screen reader says for the clear button ("Clear target date").
 */
internal class OptionalDateWords(
    val empty: String,
    val clear: String,
)

/**
 * A [DateField] for a date that may be left out (a goal's target date): with no date it says
 * [OptionalDateWords.empty], and with one it has a clear button beside it.
 *
 * - **Choosing.** As [DateField]. With no date the dialog opens on [opensOn]'s month with no day chosen, so OK alone
 *   reports nothing.
 * - **Clearing.** The button reports null. It is drawn only while there is a date, is a 48dp target and is named
 *   [OptionalDateWords.clear] for TalkBack; the field itself says the label and the value, as [DateField] does.
 *
 * @param label the field's name.
 * @param date the chosen day, or null for none.
 * @param onDateChange called with the day the user picked and confirmed, or null when the date is cleared.
 * @param words what the field says with no date, and the clear button's name.
 * @param opensOn the day whose month the dialog opens on while there is no date (the caller's "today").
 */
@Composable
internal fun OptionalDateField(
    label: String,
    date: LocalDate?,
    onDateChange: (LocalDate?) -> Unit,
    words: OptionalDateWords,
    opensOn: LocalDate,
    modifier: Modifier = Modifier,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val formatter = rememberDateFormatter()
    val shown = date?.format(formatter) ?: words.empty
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        SelectField(
            label = label,
            value = shown,
            spoken = "$label, $shown",
            trailing = PftSymbol.CALENDAR,
            onClick = { open = true },
            modifier = Modifier.weight(1f),
        )
        if (date != null) {
            IconButton(onClick = { onDateChange(null) }, modifier = Modifier.padding(end = PftTheme.spacing.sm)) {
                Icon(
                    painterResource(PftSymbol.CLOSE.res),
                    contentDescription = words.clear,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    if (open) {
        DatePickerPopup(selected = date, opensOn = date ?: opensOn, onPick = onDateChange) { open = false }
    }
}

/**
 * The M3 date picker dialog of both date fields, the one opt-in to M3's experimental date picker.
 *
 * @param selected the day chosen as it opens, or null for none.
 * @param opensOn the day whose month is shown as it opens.
 * @param onPick called with the confirmed day; not called when no day is chosen.
 * @param onClose called when the dialog is to go, after OK, Cancel, Back or a tap outside.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DatePickerPopup(
    selected: LocalDate?,
    opensOn: LocalDate,
    onPick: (LocalDate) -> Unit,
    onClose: () -> Unit,
) {
    val state =
        rememberDatePickerState(
            initialSelectedDateMillis = selected?.toPickerMillis(),
            initialDisplayedMonthMillis = opensOn.toPickerMillis(),
        )
    DatePickerDialog(
        onDismissRequest = onClose,
        confirmButton = {
            TextButton(
                onClick = {
                    onClose()
                    state.selectedDateMillis?.let { onPick(it.toPickerDate()) }
                },
            ) { Text(stringResource(R.string.date_picker_ok)) }
        },
        dismissButton = {
            TextButton(onClick = onClose) { Text(stringResource(R.string.date_picker_cancel)) }
        },
    ) { DatePicker(state) }
}
