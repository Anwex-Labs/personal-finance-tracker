package dev.imagh.pft.app.ui.recurring

import dev.imagh.pft.recurring.RecurringLimits
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.schedule.OccurrenceEngine
import dev.imagh.pft.recurring.schedule.RecurrenceSchedule
import java.time.LocalDate

/**
 * What the line under the schedule says (plan ED17), so a backlog is never a surprise.
 *
 * @property next the first due date after today, or null when the rule has no more dates. The first date itself
 *   when it is still ahead.
 * @property dueNow how many dates up to and including today saving will write at once (the same dates
 *   catch-up writes): 0 for a first date still ahead, and always 0 while editing, because an existing rule has
 *   been caught up already.
 * @property mode what happens to those dates: "Ask me first" ([RuleMode.CONFIRM]) leaves them waiting, "Add
 *   automatically" ([RuleMode.AUTO]) adds them.
 */
internal data class SchedulePreview(
    val next: LocalDate?,
    val dueNow: Int,
    val mode: RuleMode,
)

/**
 * The preview of this form, or null while there is nothing true to say: the form is not loaded, the schedule is not
 * a valid one, or the first date is older than core takes ([RecurringLimits.MAX_PAST_START_DAYS], so a daily
 * rule from year 1 never builds hundreds of thousands of dates on every keystroke; the save says why).
 */
internal fun RecurringEditUiState.preview(): SchedulePreview? {
    val schedule = scheduleOrNull()
    val day = today
    return if (schedule != null && day != null && !schedule.startsTooLongAgo(day)) previewOf(schedule, day) else null
}

/** True when the first date is further back than core takes for a new rule. */
private fun RecurrenceSchedule.startsTooLongAgo(today: LocalDate): Boolean =
    start < today.minusDays(RecurringLimits.MAX_PAST_START_DAYS.toLong())

private fun RecurringEditUiState.previewOf(
    schedule: RecurrenceSchedule,
    today: LocalDate,
): SchedulePreview =
    SchedulePreview(
        next = OccurrenceEngine.firstOnOrAfter(schedule, today.plusDays(1)),
        dueNow = if (editing) 0 else OccurrenceEngine.dueDates(schedule, schedule.start, today).size,
        mode = mode,
    )
