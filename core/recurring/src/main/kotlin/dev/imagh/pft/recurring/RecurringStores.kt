package dev.imagh.pft.recurring

/**
 * The two stores the recurring services write, handed over together so each service stays within detekt's
 * constructor limit (plan ED12). A plain holder: no behaviour.
 *
 * @property rules the rule store.
 * @property occurrences the occurrence store.
 */
class RecurringStores(
    val rules: RecurringRuleRepository,
    val occurrences: OccurrenceRepository,
)
