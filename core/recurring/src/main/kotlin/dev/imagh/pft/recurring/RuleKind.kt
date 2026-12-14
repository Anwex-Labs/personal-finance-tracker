package dev.imagh.pft.recurring

/** What a recurring rule is for: it decides the wording (a subscription's name is its "Provider") and one rule. */
enum class RuleKind {
    /** Any repeating expense, income or transfer (rent, salary, a monthly saving). */
    RECURRING,

    /** A repeating **expense** the user pays a provider for (plan ED4): never income, never a transfer. */
    SUBSCRIPTION,
}
