package dev.imagh.pft.ledger.transaction

import dev.imagh.pft.ledger.entity.EntityRepository
import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.ids.GoalId
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.ids.TransactionId

/**
 * Where transactions (the payment facts) are stored: the persistence boundary, implemented with
 * Room in `app`. It holds no business logic. The month, filter and search reads are not here: they are
 * [dev.imagh.pft.ledger.query.TransactionQueries].
 */
interface TransactionRepository : EntityRepository<LedgerTransaction, TransactionId> {
    /**
     * True if a **live** (not deleted) transaction is on account [id], an archived account included.
     * A deleted transaction does not count, so it never blocks deleting the account. Not an
     * existence check on the account itself.
     */
    suspend fun isAccountInUse(id: AccountId): Boolean

    /**
     * Every transaction whose `transfer_group_id` is [groupId], **tombstones included**, in no
     * particular order (the service sorts): the legs of one transfer, normally two.
     */
    suspend fun legsOfGroup(groupId: String): List<LedgerTransaction>

    /**
     * Every **live** (not deleted) transaction tied to loan [id], whichever way: its EMIs (`loan_id`) and the
     * purchase converted into it (`neutralised_by_loan_id`), in no particular order (callers sort). The loan's own
     * state does not matter. Each row comes back with its budget assignments, like every other read.
     */
    suspend fun linkedToLoan(id: LoanId): List<LedgerTransaction>

    /**
     * Every **live** (not deleted) transaction that is a contribution to goal [id] (`goal_id`), in no particular
     * order (callers sort). A transfer appears once, as its incoming leg (only that leg holds the link). The
     * goal's own state does not matter. Each row comes back with its budget assignments, like every other read.
     */
    suspend fun linkedToGoal(id: GoalId): List<LedgerTransaction>
}
