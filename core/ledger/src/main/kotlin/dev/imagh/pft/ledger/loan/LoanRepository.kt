package dev.imagh.pft.ledger.loan

import dev.imagh.pft.ledger.entity.EntityRepository
import dev.imagh.pft.ledger.ids.LoanId

/**
 * Where loans are stored: [EntityRepository]'s read and write plus the one list the loan reads need. Implemented
 * with Room in `app`; holds no business logic. The only new interface of slice F (plan FD17): the core to Room
 * persistence boundary every entity has.
 */
interface LoanRepository : EntityRepository<Loan, LoanId> {
    /**
     * Every loan that is not tombstoned, closed ones included, in no particular order (the reads that list them
     * sort and split).
     */
    suspend fun allLive(): List<Loan>
}
