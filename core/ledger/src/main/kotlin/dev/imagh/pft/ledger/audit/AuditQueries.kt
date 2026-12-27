package dev.imagh.pft.ledger.audit

import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.ids.GoalId
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.ledger.ids.TransactionId

/**
 * The read side of the audit trail for one transaction (slice C D5), one budget (slice D D4e), one recurring rule
 * (slice E E4e), one loan (slice F F6d) or one goal (slice G G5d): the persistence boundary behind the detail screens'
 * history. Implemented with Room in `app`.
 */
interface AuditQueries {
    /**
     * Every audit entry about transaction [id] and about each of its lines, **removed lines included**
     * (their entries are history, not live data), oldest first. Ties on time are broken by the entry's
     * own id, so the order is total. Entries of any other transaction or its lines are never returned.
     * An unknown id gives an empty list.
     */
    suspend fun forTransaction(id: TransactionId): List<AuditEntry>

    /**
     * Every audit entry about budget [id] and about each of its limit revisions (plan BD1, D4e): the budget's own
     * (`budget`) and its revisions' (`budget_revision`), found through the revisions' `budget_id`, so a revision
     * is included whatever its state and the entries of a **deleted** budget are still returned. Oldest first;
     * ties on time are broken by the entry's own id, so the order is total. Entries of any other budget, or of
     * another kind of record that happens to share an id, are never returned. An unknown id gives an empty list.
     */
    suspend fun forBudget(id: BudgetId): List<AuditEntry>

    /**
     * Every audit entry about recurring rule [id] and about each of its occurrences (plan ED18, E4e): the rule's own
     * (`recurring_rule`) and its occurrences' (`recurring_occurrence`), found through the occurrences' `rule_id`, so
     * the entries of a **deleted** rule are still returned (occurrences are never deleted). Oldest first; ties on
     * time are broken by the entry's own id, so the order is total. Entries of any other rule, or of another kind of
     * record that happens to share an id, are never returned. An unknown id gives an empty list.
     */
    suspend fun forRecurringRule(id: RecurringRuleId): List<AuditEntry>

    /**
     * Every audit entry about loan [id] (plan FD14, F6d): its own (`loan`) rows only, a loan having no child
     * records of its own to audit (an EMI is an ordinary transaction with its own history). The entries of a
     * **deleted** loan are still returned. Oldest first; ties on time are broken by the entry's own id, so the
     * order is total. Entries of any other loan, or of another kind of record that happens to share the id, are
     * never returned. An unknown id gives an empty list.
     */
    suspend fun forLoan(id: LoanId): List<AuditEntry>

    /**
     * Every audit entry about goal [id] (plan GD8, G5d): its own (`goal`) rows only. A contribution is a link held
     * on an ordinary transaction, so adding or removing one writes to that transaction's history, not the goal's.
     * The entries of a **deleted** goal are still returned. Oldest first; ties on time are broken by the entry's own
     * id, so the order is total. Entries of any other goal, or of another kind of record that happens to share the
     * id, are never returned. An unknown id gives an empty list.
     */
    suspend fun forGoal(id: GoalId): List<AuditEntry>
}
