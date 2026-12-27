package dev.imagh.pft.ledger.goal

import dev.imagh.pft.ledger.fakes.LedgerTestKit
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe

/** A goal service over the in-memory kit, with the helpers its specs share. */
internal class GoalFixture {
    val kit = LedgerTestKit()
    val service get() = kit.goals
    val trail get() = kit.store.auditLog.entries

    /** The audit entries of goals only (first-run setup writes some of its own). */
    fun goalTrail() = trail.filter { it.entityType == "goal" }

    /** The stored goals: the rows themselves, not the service's view. */
    fun stored() = kit.goalRepository.all()

    /** Runs first-run setup; call first. */
    suspend fun start(): GoalFixture {
        kit.initialise()
        return this
    }

    suspend fun created(name: String = "Emergency fund"): Goal = service.create(aGoalDraft(name = name))

    /** Runs [call], which must be refused with [E]; the stored rows and the audit trail are unchanged. */
    suspend inline fun <reified E : Throwable> shouldRefuse(crossinline call: suspend () -> Unit): E {
        val rows = stored()
        val entries = trail.toList()
        val error = shouldThrow<E> { call() }
        stored() shouldBe rows
        trail.toList() shouldBe entries
        return error
    }
}
