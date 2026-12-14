package dev.imagh.pft.recurring

/** Where a rule is in its life (plan ED10); a deleted rule is a tombstone, not a status. */
enum class RuleStatus {
    /** Falls due on its schedule. */
    ACTIVE,

    /** On hold since [RecurringRule.statusSince]; nothing falls due until it is resumed. */
    PAUSED,

    /** Stopped since [RecurringRule.statusSince]. */
    CANCELLED,
}
