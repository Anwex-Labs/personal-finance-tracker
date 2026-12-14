package dev.imagh.pft.app.ui.home

import dev.imagh.pft.recurring.DueItem
import dev.imagh.pft.recurring.HomeUpcoming

/**
 * What Home's Upcoming section shows (plan ED13, ED15): the dates that wait for the user, then the ones due within
 * the next week, at most [dev.imagh.pft.recurring.RecurringLimits.HOME_ROWS] rows in all, in core's order (waiting
 * first, oldest first, so an overdue one leads). Plain core values, no strings or callbacks: the rows are drawn by
 * [UpcomingRowMapper].
 *
 * @property items the rows, in order. Empty when nothing waits and nothing is due soon: the section is then not
 *   shown at all ([shown]).
 * @property total every waiting and soon-due date, shown or not, for "See all (n)" ([UpcomingRowMapper.seeAll]).
 */
internal data class UpcomingState(
    val items: List<DueItem> = emptyList(),
    val total: Int = 0,
) {
    /** Whether Home draws the section: only when there is something to show. */
    val shown: Boolean get() = items.isNotEmpty()

    companion object {
        /** The section for core's [home] read: its waiting rows, then its upcoming ones. */
        fun of(home: HomeUpcoming): UpcomingState = UpcomingState(home.needsYou + home.upcoming, home.total)
    }
}
