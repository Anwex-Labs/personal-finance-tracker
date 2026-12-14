package dev.imagh.pft.recurring

/**
 * What the Home reminder shows (plan ED13): at most [RecurringLimits.HOME_ROWS] rows in all, the waiting ones
 * first (oldest, so the overdue ones lead), then the dates due in the next [RecurringLimits.LOOKAHEAD_DAYS].
 *
 * @param needsYou the waiting rows shown.
 * @param upcoming the upcoming rows shown, only the room the waiting ones left.
 * @param total every waiting and upcoming date, shown or not, for "See all".
 */
data class HomeUpcoming(
    val needsYou: List<DueItem>,
    val upcoming: List<DueItem>,
    val total: Int,
)
