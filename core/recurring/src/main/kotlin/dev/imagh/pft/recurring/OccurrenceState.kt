package dev.imagh.pft.recurring

/** What became of one due date of a rule (plan ED5). CREATED and SKIPPED are final. */
enum class OccurrenceState {
    /** The date is waiting for the user: ask-first, or an automatic one that could not be created. */
    PENDING,

    /** A transaction was added for the date (by catch-up or by the user's confirmation). */
    CREATED,

    /** The user (or a resume after a pause) decided no transaction is wanted for the date. */
    SKIPPED,
}
