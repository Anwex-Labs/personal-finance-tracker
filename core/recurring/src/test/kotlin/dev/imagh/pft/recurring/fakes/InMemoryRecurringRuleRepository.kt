package dev.imagh.pft.recurring.fakes

import dev.imagh.pft.ledger.fakes.InMemoryEntityRepository
import dev.imagh.pft.ledger.fakes.InMemoryLedgerStore
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.recurring.RecurringRule
import dev.imagh.pft.recurring.RecurringRuleRepository

/**
 * The in-memory [RecurringRuleRepository]: the generic fake plus the live query. A rule's tags are kept with the
 * row (they are part of [RecurringRule]); the Room version writes them to their own table in the same
 * transaction. [allLive] returns the rows **newest first**, deliberately not in insertion order: the contract
 * promises no order, so a service test that passes only because the fake happens to return insertion order is
 * exposed here. [rulesOfLoan] keeps tombstones and is newest first for the same reason.
 */
class InMemoryRecurringRuleRepository(
    ledger: InMemoryLedgerStore,
) : InMemoryEntityRepository<RecurringRule, RecurringRuleId>(ledger, "recurring_rule"),
    RecurringRuleRepository {
    override suspend fun allLive(): List<RecurringRule> = rows.all().filterNot { it.meta.isDeleted }.reversed()

    override suspend fun rulesOfLoan(loanId: LoanId): List<RecurringRule> =
        rows
            .all()
            .filter {
                it.loanId == loanId
            }.reversed()
}
