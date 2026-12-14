package dev.imagh.pft.recurring

import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.ledger.matchers.shouldHaveCompleteAuditFields
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

/** The occurrence model: what became of one due date (plan ED5). */
class OccurrenceTest :
    FunSpec({
        test("a created occurrence audits its rule, date, state and transaction") {
            val occurrence = anOccurrence(state = OccurrenceState.CREATED, transactionId = "t1")

            occurrence.shouldHaveCompleteAuditFields()
            occurrence.auditFields() shouldBe
                mapOf(
                    "rule_id" to "r1",
                    "due_date" to "2026-11-01",
                    "state" to "CREATED",
                    "transaction_id" to "t1",
                )
            occurrence.transactionId shouldBe TransactionId("t1")
        }

        test("a pending and a skipped occurrence audit no transaction") {
            anOccurrence(state = OccurrenceState.PENDING).auditFields()["transaction_id"] shouldBe null
            anOccurrence(state = OccurrenceState.SKIPPED).auditFields()["transaction_id"] shouldBe null
        }

        test("CREATED without a transaction id fails closed") {
            shouldThrow<IllegalArgumentException> { anOccurrence(state = OccurrenceState.CREATED) }
        }

        test("PENDING with a transaction id fails closed") {
            shouldThrow<IllegalArgumentException> {
                anOccurrence(state = OccurrenceState.PENDING, transactionId = "t1")
            }
        }

        test("SKIPPED with a transaction id fails closed") {
            shouldThrow<IllegalArgumentException> {
                anOccurrence(state = OccurrenceState.SKIPPED, transactionId = "t1")
            }
        }
    })
