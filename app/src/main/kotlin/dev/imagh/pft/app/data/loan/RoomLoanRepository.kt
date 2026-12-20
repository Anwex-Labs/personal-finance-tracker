package dev.imagh.pft.app.data.loan

import dev.imagh.pft.app.data.common.RoomEntityRepository
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.loan.Loan
import dev.imagh.pft.ledger.loan.LoanRepository

/** The Room implementation of core's [LoanRepository]: the shared base plus the one loan query. */
class RoomLoanRepository(
    private val dao: LoanDao,
) : RoomEntityRepository<Loan, LoanEntity, LoanId>(dao, "loan", LoanMapper),
    LoanRepository {
    override suspend fun allLive(): List<Loan> = dao.allLive().map(LoanMapper::toModel)
}
