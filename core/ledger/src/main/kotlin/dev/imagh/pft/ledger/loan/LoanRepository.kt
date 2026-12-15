package dev.imagh.pft.ledger.loan

import dev.imagh.pft.ledger.entity.EntityRepository
import dev.imagh.pft.ledger.ids.LoanId

/**
 * Where loans are stored: [EntityRepository]'s read and write, and nothing more yet. Implemented with Room in
 * `app`; holds no business logic. The only new interface of slice F (plan FD17): the core to Room persistence
 * boundary every entity has.
 */
interface LoanRepository : EntityRepository<Loan, LoanId>
