package dev.imagh.pft.ledger.fakes

import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.loan.Loan
import dev.imagh.pft.ledger.loan.LoanRepository

/**
 * The in-memory [LoanRepository]: the generic fake, since a loan has no queries of its own yet. Every write
 * is checked for a complete `auditFields()` by [InMemoryEntityRepository].
 */
class InMemoryLoanRepository(
    ledger: InMemoryLedgerStore,
) : InMemoryEntityRepository<Loan, LoanId>(ledger, "loan"),
    LoanRepository
