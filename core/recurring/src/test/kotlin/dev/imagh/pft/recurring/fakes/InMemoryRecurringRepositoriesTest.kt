package dev.imagh.pft.recurring.fakes

import dev.imagh.pft.ledger.entity.EntityMeta
import dev.imagh.pft.ledger.fakes.LedgerTestKit
import dev.imagh.pft.ledger.ids.DeviceId
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.ids.OccurrenceId
import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.ledger.ids.UserId
import dev.imagh.pft.recurring.OccurrenceState
import dev.imagh.pft.recurring.RuleKind
import dev.imagh.pft.recurring.aRule
import dev.imagh.pft.recurring.anOccurrence
import dev.imagh.pft.recurring.day
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.time.Instant

private fun meta(id: String) = EntityMeta(RecurringRuleId(id), Instant.EPOCH, Instant.EPOCH, UserId("u"), DeviceId("d"))

/** The fakes are tested like code (digest "Test quality"): what they promise the service tests. */
class InMemoryRecurringRepositoriesTest :
    FunSpec({
        test("allLive skips tombstones and returns newest first") {
            val rules = InMemoryRecurringRuleRepository(LedgerTestKit().store)
            val first = aRule(name = "First").copy(meta = meta("r1"))
            val second = aRule(name = "Second").copy(meta = meta("r2").copy(deletedAt = Instant.EPOCH))
            val third = aRule(name = "Third").copy(meta = meta("r3"))
            listOf(first, second, third).forEach { rules.insert(it) }

            rules.allLive() shouldBe listOf(third, first)
        }

        test("rulesOfLoan returns that loan's rules, deleted ones included, and no other rule") {
            val rules = InMemoryRecurringRuleRepository(LedgerTestKit().store)

            fun emi(
                id: String,
                loan: String,
                deleted: Boolean = false,
            ) = aRule(kind = RuleKind.EMI, loanId = loan).copy(
                meta = meta(id).let { if (deleted) it.copy(deletedAt = Instant.EPOCH) else it },
            )
            val live = emi("r1", "loan-1")
            val tombstone = emi("r2", "loan-1", deleted = true)
            val elsewhere = emi("r3", "loan-2")
            val plain = aRule(name = "Rent").copy(meta = meta("r4"))
            listOf(live, tombstone, elsewhere, plain).forEach { rules.insert(it) }

            rules.rulesOfLoan(LoanId("loan-1")) shouldBe listOf(tombstone, live)
            rules.rulesOfLoan(LoanId("loan-2")) shouldBe listOf(elsewhere)
            rules.rulesOfLoan(LoanId("none")) shouldBe emptyList()
        }

        test("a rule's tags are stored and read back with it") {
            val rules = InMemoryRecurringRuleRepository(LedgerTestKit().store)
            val tagged = aRule(tagIds = setOf("t1", "t2"))
            rules.insert(tagged)

            rules.get(tagged.meta.id)?.tagIds shouldBe tagged.tagIds
        }

        test("an occurrence for a rule and due date that already has one is refused, like the unique index") {
            val occurrences = InMemoryOccurrenceRepository(LedgerTestKit().store)
            occurrences.insert(anOccurrence(id = "o1", ruleId = "r1", dueDate = day(2026, 11, 1)))

            shouldThrow<IllegalStateException> {
                occurrences.insert(anOccurrence(id = "o2", ruleId = "r1", dueDate = day(2026, 11, 1)))
            }
            occurrences.all().map { it.meta.id } shouldBe listOf(OccurrenceId("o1"))
        }

        test("the same due date for another rule, and another due date for the same rule, are fine") {
            val occurrences = InMemoryOccurrenceRepository(LedgerTestKit().store)
            occurrences.insert(anOccurrence(id = "o1", ruleId = "r1", dueDate = day(2026, 11, 1)))
            occurrences.insert(anOccurrence(id = "o2", ruleId = "r2", dueDate = day(2026, 11, 1)))
            occurrences.insert(anOccurrence(id = "o3", ruleId = "r1", dueDate = day(2026, 12, 1)))

            occurrences.all().size shouldBe 3
        }

        test(
            "moving an occurrence onto another's rule and due date by update is refused, but updating itself is fine",
        ) {
            val occurrences = InMemoryOccurrenceRepository(LedgerTestKit().store)
            val one = anOccurrence(id = "o1", ruleId = "r1", dueDate = day(2026, 11, 1))
            occurrences.insert(one)
            occurrences.insert(anOccurrence(id = "o2", ruleId = "r1", dueDate = day(2026, 12, 1)))

            occurrences.update(one.copy(state = OccurrenceState.SKIPPED))
            shouldThrow<IllegalStateException> {
                occurrences.update(anOccurrence(id = "o2", ruleId = "r1", dueDate = day(2026, 11, 1)))
            }
            occurrences.get(OccurrenceId("o1"))?.state shouldBe OccurrenceState.SKIPPED
        }

        test("forRule returns only that rule's occurrences, newest first") {
            val occurrences = InMemoryOccurrenceRepository(LedgerTestKit().store)
            val a = anOccurrence(id = "o1", ruleId = "r1", dueDate = day(2026, 11, 1))
            val b = anOccurrence(id = "o2", ruleId = "r2", dueDate = day(2026, 11, 1))
            val c = anOccurrence(id = "o3", ruleId = "r1", dueDate = day(2026, 12, 1))
            listOf(a, b, c).forEach { occurrences.insert(it) }

            occurrences.forRule(RecurringRuleId("r1")) shouldBe listOf(c, a)
            occurrences.forRule(RecurringRuleId("none")) shouldBe emptyList()
        }
    })
