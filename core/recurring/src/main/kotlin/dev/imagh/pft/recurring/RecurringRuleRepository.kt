package dev.imagh.pft.recurring

import dev.imagh.pft.ledger.entity.EntityRepository
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.ids.RecurringRuleId

/**
 * Where recurring rules are stored: [EntityRepository]'s read and write plus the one query rules need.
 * Implemented with Room in `app` (step E3), which keeps a rule's tags with its row; holds no business logic
 * (the services sort, filter by status and check references).
 */
interface RecurringRuleRepository : EntityRepository<RecurringRule, RecurringRuleId> {
    /** Every rule that is not tombstoned (any status), in no particular order: the callers sort. */
    suspend fun allLive(): List<RecurringRule>

    /**
     * Every rule whose `loan_id` is [loanId], **deleted ones included**, in no particular order: a loan's EMI
     * schedule is found (and its tombstone restored) through it (slice F, plan FD9). A loan has at most one live
     * EMI rule; its deleted ones are schedules its own delete tombstoned.
     */
    suspend fun rulesOfLoan(loanId: LoanId): List<RecurringRule>
}
