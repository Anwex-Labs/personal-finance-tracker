package dev.imagh.pft.recurring

/** What a recurring rule is for: it decides the wording (a subscription's name is its "Provider") and one rule. */
enum class RuleKind {
    /** Any repeating expense, income or transfer (rent, salary, a monthly saving). */
    RECURRING,

    /** A repeating **expense** the user pays a provider for (plan ED4): never income, never a transfer. */
    SUBSCRIPTION,

    /**
     * A loan's monthly instalment (slice F, FD9): an **expense** managed from its loan, never created or edited
     * through [RecurringService] (it refuses with `LedgerError.ManagedByLoan`). Stored by name, so adding it is
     * additive. A rule is an EMI exactly when it has a [RecurringRule.loanId].
     */
    EMI,
}
