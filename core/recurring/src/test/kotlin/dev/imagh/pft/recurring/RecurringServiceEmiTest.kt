package dev.imagh.pft.recurring

import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.audit.FieldChange
import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.ledger.matchers.shouldHaveAudited
import dev.imagh.pft.ledger.validation.LedgerError
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

/**
 * An EMI rule belongs to its loan (slice F, FD9): this service refuses to create, edit, delete or restore one, so
 * the loan's own writer is the only way to change it, while pausing, resuming and cancelling stay open to the user.
 * The rule is seeded straight through the audited writer, as that writer will, and every refusal writes no row and
 * no audit entry.
 */
class RecurringServiceEmiTest :
    FunSpec({
        /** A live ACTIVE EMI rule in the store, written the way the loan's writer will write it. */
        suspend fun RecurringFixture.emiRule(): RecurringRule =
            kit.writer.create(ruleRepository, RecurringRuleId("emi-1")) { meta ->
                aRule(
                    name = "Home loan",
                    kind = RuleKind.EMI,
                    loanId = "loan-1",
                    accountId = account.meta.id.value,
                    categoryId = expenseCategory.meta.id.value,
                    mode = RuleMode.AUTO,
                ).copy(meta = meta)
            }

        context("create, edit, delete and restore are refused as managed by the loan") {
            test("a new EMI rule cannot be created through the service") {
                val f = RecurringFixture.ready()

                f.shouldRefuse<LedgerError.ManagedByLoan> { f.create(f.draft(kind = RuleKind.EMI)) }
            }

            test("an edit of an EMI rule is refused, however small") {
                val f = RecurringFixture.ready()
                val rule = f.emiRule()

                f.shouldRefuse<LedgerError.ManagedByLoan> {
                    f.service.edit(rule.meta.id, anEdit(rule, name = "Renamed"))
                }
                f.shouldRefuse<LedgerError.ManagedByLoan> { f.service.edit(rule.meta.id, anEdit(rule)) }
            }

            test("deleting an EMI rule is refused and it stays live") {
                val f = RecurringFixture.ready()
                val rule = f.emiRule()

                f.shouldRefuse<LedgerError.ManagedByLoan> { f.service.delete(rule.meta.id) }

                f.service.get(rule.meta.id) shouldBe rule
            }

            test("restoring a deleted EMI rule is refused and it stays deleted") {
                val f = RecurringFixture.ready()
                val rule = f.emiRule()
                f.kit.writer.delete(f.ruleRepository, rule.meta.id)

                f.shouldRefuse<LedgerError.ManagedByLoan> { f.service.restore(rule.meta.id) }

                f.service.get(rule.meta.id) shouldBe null
            }

            test("deleting an EMI rule that is already deleted is refused too") {
                val f = RecurringFixture.ready()
                val rule = f.emiRule()
                f.kit.writer.delete(f.ruleRepository, rule.meta.id)

                f.shouldRefuse<LedgerError.ManagedByLoan> { f.service.delete(rule.meta.id) }
            }

            test("the message names nothing the user typed") {
                val f = RecurringFixture.ready()
                val rule = f.emiRule()

                val error = f.shouldRefuse<LedgerError.ManagedByLoan> { f.service.delete(rule.meta.id) }

                error.message!!.contains("Home loan") shouldBe false
                error.message!!.contains("loan-1") shouldBe false
            }

            test("an ordinary rule is still edited, deleted and restored beside it") {
                val f = RecurringFixture.ready()
                f.emiRule()
                val rule = f.create()

                val edited = f.service.edit(rule.meta.id, anEdit(rule, name = "Flat rent"))
                val deleted = f.service.delete(rule.meta.id)
                val restored = f.service.restore(rule.meta.id)

                edited.name shouldBe "Flat rent"
                deleted.meta.isDeleted shouldBe true
                restored.meta.isDeleted shouldBe false
            }
        }

        context("pause, resume and cancel still work on an EMI rule") {
            test("pausing writes an audited status change") {
                val f = RecurringFixture.ready()
                val rule = f.emiRule()

                val paused = f.service.pause(rule.meta.id, RecurringFixture.TODAY)

                paused.status shouldBe RuleStatus.PAUSED
                paused.kind shouldBe RuleKind.EMI
                f.trail.shouldHaveAudited(
                    "recurring_rule",
                    rule.meta.id.value,
                    AuditAction.UPDATE,
                    changes =
                        mapOf(
                            "status" to FieldChange("ACTIVE", "PAUSED"),
                            "status_since" to FieldChange(null, RecurringFixture.TODAY.toString()),
                        ),
                    userId = f.me.user.id,
                )
            }

            test("resuming a paused EMI rule makes it active again") {
                val f = RecurringFixture.ready()
                val rule = f.emiRule()
                f.service.pause(rule.meta.id, RecurringFixture.TODAY)

                val resumed = f.service.resume(rule.meta.id, RecurringFixture.TODAY.plusDays(1))

                resumed.status shouldBe RuleStatus.ACTIVE
                resumed.statusSince shouldBe null
            }

            test("cancelling an EMI rule stops it, audited, and keeps its loan") {
                val f = RecurringFixture.ready()
                val rule = f.emiRule()

                val cancelled = f.service.cancel(rule.meta.id, RecurringFixture.TODAY)

                cancelled.status shouldBe RuleStatus.CANCELLED
                cancelled.loanId shouldBe rule.loanId
                f.trail.shouldHaveAudited(
                    "recurring_rule",
                    rule.meta.id.value,
                    AuditAction.UPDATE,
                    changes =
                        mapOf(
                            "status" to FieldChange("ACTIVE", "CANCELLED"),
                            "status_since" to FieldChange(null, RecurringFixture.TODAY.toString()),
                        ),
                    userId = f.me.user.id,
                )
            }
        }
    })
