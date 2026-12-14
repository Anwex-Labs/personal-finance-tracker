package dev.imagh.pft.app.ui.recurring

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dev.imagh.pft.R
import dev.imagh.pft.app.ui.common.Hint
import dev.imagh.pft.recurring.RuleMode
import java.time.format.DateTimeFormatter

/** The skeleton the next date is written in: weekday, month, day ("Tue, Jan 5"). */
private const val NEXT_SKELETON = "EEEMMMd"

/**
 * The live lines under the schedule (plan ED17), from [RecurringEditUiState.preview]: what saving does with the dates
 * that are already due ("2 past dates will wait for you" or "... will be added now"; a first date that is today says
 * so in its own words) and "Next: Tue, Jan 5". Nothing is drawn while the form has no valid schedule to describe.
 */
internal fun LazyListScope.previewLines(state: RecurringEditUiState) {
    val preview = state.preview() ?: return
    val startsToday = state.startsOn != null && state.startsOn == state.today
    // One item, so the lines are composed (and read) together.
    item {
        Column {
            if (preview.dueNow > 0) Hint(dueText(preview, startsToday))
            preview.next?.let { Hint(stringResource(R.string.recurring_preview_next, nextFormatter().format(it))) }
        }
    }
}

@Composable
private fun dueText(
    preview: SchedulePreview,
    startsToday: Boolean,
): String {
    val waits = preview.mode == RuleMode.CONFIRM
    return if (startsToday && preview.dueNow == 1) {
        stringResource(if (waits) R.string.recurring_preview_today_wait else R.string.recurring_preview_today_added)
    } else {
        val plural = if (waits) R.plurals.recurring_preview_past_wait else R.plurals.recurring_preview_past_added
        pluralStringResource(plural, preview.dueNow, preview.dueNow)
    }
}

@Composable
private fun nextFormatter(): DateTimeFormatter {
    val locale = LocalConfiguration.current.locales[0]
    return remember(locale) {
        DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, NEXT_SKELETON), locale)
    }
}
