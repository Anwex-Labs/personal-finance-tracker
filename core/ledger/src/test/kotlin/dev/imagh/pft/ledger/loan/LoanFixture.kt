package dev.imagh.pft.ledger.loan

import dev.imagh.pft.ledger.fakes.LedgerTestKit
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe

/** A loan service over the in-memory kit, with the helpers its specs share. */
internal class LoanFixture {
    val kit = LedgerTestKit()
    val service get() = kit.loans
    val trail get() = kit.store.auditLog.entries

    /** The audit entries of loans only (first-run setup writes some of its own). */
    fun loanTrail() = trail.filter { it.entityType == "loan" }

    /** The stored loans: the rows themselves, not the service's view. */
    fun stored() = kit.loanRepository.all()

    suspend fun created(draft: LoanDraft = aDraft()): Loan = service.create(draft)

    /** Runs [call], which must be refused with [E]; the stored rows and the audit trail are unchanged. */
    suspend inline fun <reified E : Throwable> shouldRefuse(crossinline call: suspend () -> Unit): E {
        val rows = stored()
        val entries = trail.toList()
        val error = shouldThrow<E> { call() }
        stored() shouldBe rows
        trail shouldHaveSize entries.size
        trail.toList() shouldBe entries
        return error
    }
}
