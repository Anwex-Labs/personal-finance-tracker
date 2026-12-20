package dev.imagh.pft.ledger.fakes

import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.loan.Loan
import dev.imagh.pft.ledger.loan.LoanRepository

/**
 * The in-memory [LoanRepository]: the generic fake plus the loan list. Every write is checked for a complete
 * `auditFields()` by [InMemoryEntityRepository]. [allLive] returns the rows **newest first**, deliberately not in
 * insertion order: the contract promises no order (Room returns none without an `ORDER BY`), so a test that passes
 * only because the fake happens to return insertion order is exposed here.
 */
class InMemoryLoanRepository(
    ledger: InMemoryLedgerStore,
) : InMemoryEntityRepository<Loan, LoanId>(ledger, "loan"),
    LoanRepository {
    override suspend fun allLive(): List<Loan> = rows.all().filterNot { it.meta.isDeleted }.reversed()
}
