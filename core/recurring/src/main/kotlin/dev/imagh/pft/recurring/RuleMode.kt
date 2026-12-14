package dev.imagh.pft.recurring

/** What happens when a rule's date falls due (plan ED5, §12 Q4). */
enum class RuleMode {
    /** The transaction is added by catch-up with no question asked, flagged unverified. */
    AUTO,

    /** The date waits for the user, who confirms or skips it ("Ask me first"). */
    CONFIRM,
}
