package dev.imagh.pft.recurring

/**
 * The recurring module's static limits (CLAUDE.md §3.5: static values are typed constants; plan ED19).
 * Per-rule choices (mode, status, schedule) are user data in the database, audited when they change; only
 * the bounds are here.
 */
object RecurringLimits {
    /** Largest "every N" of a schedule: every 99 days, weeks, months or years. */
    const val MAX_EVERY = 99

    /** Most occurrences a schedule may be limited to ("ends after N times"). */
    const val MAX_COUNT = 1_200

    /** How many days before today a new rule's first date may be (so catch-up has a bounded first run). */
    const val MAX_PAST_START_DAYS = 366

    /** How many days ahead of today the app lists upcoming dates and the Home reminder looks. */
    const val LOOKAHEAD_DAYS = 7

    /**
     * The widest window [RecurringOverview.upcoming] answers (a year), so a daily rule cannot make one read
     * build billions of dates.
     */
    const val MAX_LOOKAHEAD_DAYS = 366

    /** Upcoming rows the Home screen shows. */
    const val HOME_ROWS = 3

    /** Dates a rule's detail lists under "Upcoming". */
    const val DETAIL_DATES = 24
}
