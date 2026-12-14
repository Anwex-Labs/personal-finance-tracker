package dev.imagh.pft.recurring

import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.ledger.matchers.shouldHaveAudited
import dev.imagh.pft.ledger.validation.LedgerError
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

/** Delete, restore and read: tombstones that are audited and undoable (plan ED12, ED5). */
class RecurringServiceLifecycleTest :
    FunSpec({
        test("delete is an audited tombstone and the rule stays stored") {
            val f = RecurringFixture.ready()
            val rule = f.create()

            val deleted = f.service.delete(rule.meta.id)

            deleted.meta.isDeleted shouldBe true
            f
                .stored()
                .single()
                .meta.isDeleted shouldBe true
            f.trail.shouldHaveAudited(
                "recurring_rule",
                rule.meta.id.value,
                AuditAction.DELETE,
                userId = f.me.user.id,
            )
        }

        test("get of a deleted rule is null and a restore brings it back, audited") {
            val f = RecurringFixture.ready()
            val rule = f.create()
            f.service.delete(rule.meta.id)

            f.service.get(rule.meta.id) shouldBe null
            val restored = f.service.restore(rule.meta.id)

            restored.meta.isDeleted shouldBe false
            f.service.get(rule.meta.id) shouldBe restored
            f.trail.shouldHaveAudited("recurring_rule", rule.meta.id.value, AuditAction.RESTORE, userId = f.me.user.id)
        }

        test("deleting twice and restoring a rule that is not deleted write nothing more") {
            val f = RecurringFixture.ready()
            val rule = f.create()
            val created = f.trail.size

            f.service.restore(rule.meta.id)
            f.trail.size shouldBe created
            f.service.delete(rule.meta.id)
            f.trail.size shouldBe created + 1
            f.service.delete(rule.meta.id)
            f.trail.size shouldBe created + 1
            f.service.restore(rule.meta.id)
            f.service.restore(rule.meta.id)
            f.trail.size shouldBe created + 2
        }

        test("an unknown rule is NotFound for delete and restore, with nothing written") {
            val f = RecurringFixture.ready()

            f.shouldRefuse<LedgerError.NotFound> { f.service.delete(RecurringRuleId("nope")) }
            f.shouldRefuse<LedgerError.NotFound> { f.service.restore(RecurringRuleId("nope")) }
        }

        test("a rule whose account was archived since can still be deleted and restored") {
            val f = RecurringFixture.ready()
            val rule = f.create()
            f.kit.accounts.archive(f.account.meta.id)

            f.service.delete(rule.meta.id)

            f.service
                .restore(rule.meta.id)
                .meta.isDeleted shouldBe false
        }

        test("deleting a rule leaves its occurrences as they are") {
            val f = RecurringFixture.ready()
            val rule = f.create()
            val occurrence = anOccurrence(ruleId = rule.meta.id.value, state = OccurrenceState.SKIPPED)
            f.occurrenceRepository.insert(occurrence)

            f.service.delete(rule.meta.id)

            f.storedOccurrences() shouldBe listOf(occurrence)
        }

        test("get returns a live rule, whatever its status, and null for an unknown one") {
            val f = RecurringFixture.ready()
            val rule = f.create()
            val cancelled = rule.copy(status = RuleStatus.CANCELLED, statusSince = day(2026, 12, 6))
            f.ruleRepository.update(cancelled)

            f.service.get(rule.meta.id) shouldBe cancelled
            f.service.get(RecurringRuleId("nope")) shouldBe null
        }
    })
