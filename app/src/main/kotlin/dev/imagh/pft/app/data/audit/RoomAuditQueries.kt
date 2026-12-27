package dev.imagh.pft.app.data.audit

import dev.imagh.pft.ledger.audit.AuditEntry
import dev.imagh.pft.ledger.audit.AuditQueries
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.ids.GoalId
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.ledger.ids.TransactionId

/** The Room implementation of core's [AuditQueries]: one [AuditDao] query per read and the entry mapper, no logic. */
class RoomAuditQueries(
    private val dao: AuditDao,
) : AuditQueries {
    override suspend fun forTransaction(id: TransactionId): List<AuditEntry> =
        dao.forTransaction(id.value).map(AuditEntryMapper::toModel)

    override suspend fun forBudget(id: BudgetId): List<AuditEntry> =
        dao.forBudget(id.value).map(AuditEntryMapper::toModel)

    override suspend fun forRecurringRule(id: RecurringRuleId): List<AuditEntry> =
        dao.forRecurringRule(id.value).map(AuditEntryMapper::toModel)

    override suspend fun forLoan(id: LoanId): List<AuditEntry> =
        dao.forEntity(LOAN, id.value).map(AuditEntryMapper::toModel)

    override suspend fun forGoal(id: GoalId): List<AuditEntry> =
        dao.forEntity(GOAL, id.value).map(AuditEntryMapper::toModel)

    private companion object {
        /** The audit entity type of a loan's own rows (`Loan.auditType`). */
        const val LOAN = "loan"

        /** The audit entity type of a goal's own rows (`Goal.auditType`). */
        const val GOAL = "goal"
    }
}
