package dev.imagh.pft.recurring.loan

import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.audit.AuditSource
import dev.imagh.pft.ledger.audit.FieldChange
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.loan.LoanEdit
import dev.imagh.pft.ledger.matchers.shouldHaveAudited
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.OccurrenceState
import dev.imagh.pft.recurring.RecurringFixture
import dev.imagh.pft.recurring.RecurringFixture.Companion.TODAY
import dev.imagh.pft.recurring.RecurringStores
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.RuleStatus
import dev.imagh.pft.recurring.day
import dev.imagh.pft.recurring.fakes.FailingRuleWrites
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe

private suspend fun seeded(): RecurringFixture = RecurringFixture.ready().also { it.seedCategories() }

/** A loan whose first EMI is on the 5th of June 2026: it falls due on the 5th of every month from then. */
private fun june() = aLoanDraft(firstEmiDate = day(2026, 6, 5), tenureMonths = 24, emisBeforeTracking = 0)

private val CREATED_ON = day(2026, 6, 10)

/**
 * Closing, reopening, deleting and restoring a loan together with its EMI schedule (slice F, plan FD11, §12 Q7 and
 * Q8), and the proof that each is one transaction: a rule write that fails after the loan was written leaves the
 * loan as it was. Real services over the in-memory kit; every claim is on rows and audit entries.
 */
class LoanScheduleLifecycleTest :
    FunSpec({
        context("close") {
            test("closes the loan and cancels its rule since today, both audited") {
                val f = seeded()
                val loan = f.loanSchedules.create(aLoanDraft(), f.aSchedule(), null, TODAY)
                val rule = f.rulesOf(loan.meta.id).single()

                val closed = f.loanSchedules.close(loan.meta.id, TODAY)

                closed.closedOn shouldBe TODAY
                val cancelled = f.rulesOf(loan.meta.id).single()
                cancelled.status shouldBe RuleStatus.CANCELLED
                cancelled.statusSince shouldBe TODAY
                f.trail.shouldHaveAudited(
                    "loan",
                    loan.meta.id.value,
                    AuditAction.UPDATE,
                    changes = mapOf("closed_on" to FieldChange(null, TODAY.toString())),
                )
                f.trail.shouldHaveAudited(
                    "recurring_rule",
                    rule.meta.id.value,
                    AuditAction.UPDATE,
                    changes =
                        mapOf(
                            "status" to FieldChange("ACTIVE", "CANCELLED"),
                            "status_since" to FieldChange(null, TODAY.toString()),
                        ),
                )
            }

            test("a loan with no schedule is closed") {
                val f = seeded()
                val loan = f.loanSchedules.create(aLoanDraft(), null, null, TODAY)

                f.loanSchedules.close(loan.meta.id, TODAY).closedOn shouldBe TODAY
            }

            test("closing a closed loan writes nothing and keeps the first date") {
                val f = seeded()
                val loan = f.loanSchedules.create(aLoanDraft(), f.aSchedule(), null, TODAY)
                f.loanSchedules.close(loan.meta.id, TODAY)

                f.shouldWriteNothing { f.loanSchedules.close(loan.meta.id, TODAY.plusDays(3)) }

                f.kit.loans
                    .get(loan.meta.id)!!
                    .closedOn shouldBe TODAY
                f.rulesOf(loan.meta.id).single().statusSince shouldBe TODAY
            }

            test("an unknown or deleted loan is not found and nothing is written") {
                val f = seeded()
                val loan = f.loanSchedules.create(aLoanDraft(), f.aSchedule(), null, TODAY)
                f.loanSchedules.delete(loan.meta.id)

                f.shouldRefuseAll<LedgerError.NotFound> { f.loanSchedules.close(LoanId("ghost"), TODAY) }
                f.shouldRefuseAll<LedgerError.Deleted> { f.loanSchedules.close(loan.meta.id, TODAY) }
            }
        }

        context("reopen") {
            test("a clamped start records the loan's own days as skipped: 31 Mar and 30 Apr, not 28 Mar and 28 Apr") {
                val f = seeded()
                val loan =
                    f.loanSchedules.create(
                        aLoanDraft(firstEmiDate = day(2025, 10, 31), tenureMonths = 24, emisBeforeTracking = 4),
                        f.aSchedule(),
                        null,
                        day(2026, 3, 1),
                    )
                val rule = f.rulesOf(loan.meta.id).single()
                rule.anchorDay shouldBe 31
                f.loanSchedules.close(loan.meta.id, day(2026, 3, 5))

                f.loanSchedules.reopen(loan.meta.id, day(2026, 5, 1))

                val skipped = f.storedOccurrences().filter { it.ruleId == rule.meta.id }
                skipped.map { it.dueDate }.sorted() shouldBe listOf(day(2026, 3, 31), day(2026, 4, 30))
                skipped.map { it.state }.toSet() shouldBe setOf(OccurrenceState.SKIPPED)
                f.rulesOf(loan.meta.id).single().anchorDay shouldBe 31
            }

            test("opens the loan and resumes its rule, recording the closed dates as skipped") {
                val f = seeded()
                val loan = f.loanSchedules.create(june(), f.aSchedule(), null, CREATED_ON)
                val rule = f.rulesOf(loan.meta.id).single()
                f.loanSchedules.close(loan.meta.id, day(2026, 7, 20))

                val reopened = f.loanSchedules.reopen(loan.meta.id, day(2026, 11, 20))

                reopened.closedOn shouldBe null
                val resumed = f.rulesOf(loan.meta.id).single()
                resumed.status shouldBe RuleStatus.ACTIVE
                resumed.statusSince shouldBe null
                val skipped = f.storedOccurrences().filter { it.ruleId == rule.meta.id }
                skipped.map { it.dueDate }.sorted() shouldBe
                    listOf(day(2026, 8, 5), day(2026, 9, 5), day(2026, 10, 5), day(2026, 11, 5))
                skipped.map { it.state }.toSet() shouldBe setOf(OccurrenceState.SKIPPED)
                f.trail.shouldHaveAudited(
                    "loan",
                    loan.meta.id.value,
                    AuditAction.UPDATE,
                    changes = mapOf("closed_on" to FieldChange("2026-07-20", null)),
                )
                f.trail.shouldHaveAudited(
                    "recurring_rule",
                    rule.meta.id.value,
                    AuditAction.UPDATE,
                    changes =
                        mapOf(
                            "status" to FieldChange("CANCELLED", "ACTIVE"),
                            "status_since" to FieldChange("2026-07-20", null),
                        ),
                )
                f.trail.shouldHaveAudited(
                    "recurring_occurrence",
                    skipped
                        .first()
                        .meta.id.value,
                    AuditAction.CREATE,
                    source = AuditSource.MANUAL,
                )
            }

            test("a loan with no schedule is reopened") {
                val f = seeded()
                val loan = f.loanSchedules.create(aLoanDraft(), null, null, TODAY)
                f.loanSchedules.close(loan.meta.id, TODAY)

                f.loanSchedules.reopen(loan.meta.id, TODAY.plusDays(40)).closedOn shouldBe null
                f.storedOccurrences().shouldBeEmpty()
            }

            test("reopening an open loan writes nothing and leaves a rule the user paused paused") {
                val f = seeded()
                val loan = f.loanSchedules.create(aLoanDraft(), f.aSchedule(), null, TODAY)
                val rule = f.rulesOf(loan.meta.id).single()
                f.service.pause(rule.meta.id, TODAY)

                f.shouldWriteNothing { f.loanSchedules.reopen(loan.meta.id, TODAY.plusDays(40)) }

                f.rulesOf(loan.meta.id).single().status shouldBe RuleStatus.PAUSED
            }

            test("an unknown loan is not found and nothing is written") {
                val f = seeded()

                f.shouldRefuseAll<LedgerError.NotFound> { f.loanSchedules.reopen(LoanId("ghost"), TODAY) }
            }
        }

        context("delete") {
            test("tombstones the loan and its rule, both audited, and leaves the occurrences") {
                val f = seeded()
                val loan = f.loanSchedules.create(june(), f.aSchedule(), null, CREATED_ON)
                val rule = f.rulesOf(loan.meta.id).single()
                f.loanSchedules.close(loan.meta.id, day(2026, 7, 20))
                f.loanSchedules.reopen(loan.meta.id, day(2026, 11, 20))
                val occurrences = f.storedOccurrences()

                val deleted = f.loanSchedules.delete(loan.meta.id)

                deleted.meta.isDeleted shouldBe true
                f
                    .rulesOf(loan.meta.id)
                    .single()
                    .meta.isDeleted shouldBe true
                f.kit.loans.get(loan.meta.id) shouldBe null
                f.service.get(rule.meta.id) shouldBe null
                f.loanSchedules.scheduleOf(loan.meta.id) shouldBe null
                f.storedOccurrences() shouldBe occurrences
                f.trail.shouldHaveAudited("loan", loan.meta.id.value, AuditAction.DELETE)
                f.trail.shouldHaveAudited("recurring_rule", rule.meta.id.value, AuditAction.DELETE)
            }

            test("deleting another loan leaves this loan's rule live") {
                val f = seeded()
                val one = f.loanSchedules.create(aLoanDraft(), f.aSchedule(), null, TODAY)
                val two = f.loanSchedules.create(aLoanDraft(lender = "SBI"), f.aSchedule(), null, TODAY)

                f.loanSchedules.delete(two.meta.id)

                f.loanSchedules.scheduleOf(one.meta.id) shouldBe f.rulesOf(one.meta.id).single()
                f
                    .rulesOf(one.meta.id)
                    .single()
                    .meta.isDeleted shouldBe false
            }

            test("a loan with no schedule is deleted") {
                val f = seeded()
                val loan = f.loanSchedules.create(aLoanDraft(), null, null, TODAY)

                f.loanSchedules
                    .delete(loan.meta.id)
                    .meta.isDeleted shouldBe true
                f.stored().shouldBeEmpty()
            }

            test("deleting a deleted loan writes nothing, and an unknown loan is not found") {
                val f = seeded()
                val loan = f.loanSchedules.create(aLoanDraft(), f.aSchedule(), null, TODAY)
                f.loanSchedules.delete(loan.meta.id)

                f.shouldWriteNothing { f.loanSchedules.delete(loan.meta.id) }
                f.shouldRefuseAll<LedgerError.NotFound> { f.loanSchedules.delete(LoanId("ghost")) }
            }
        }

        context("restore") {
            test("brings the loan and its rule back as they were, both audited") {
                val f = seeded()
                val loan = f.loanSchedules.create(aLoanDraft(), f.aSchedule(RuleMode.AUTO), null, TODAY)
                f.loanSchedules.close(loan.meta.id, TODAY)
                val ruleBefore = f.rulesOf(loan.meta.id).single()
                f.loanSchedules.delete(loan.meta.id)

                val restored = f.loanSchedules.restore(loan.meta.id)

                restored.meta.isDeleted shouldBe false
                restored.closedOn shouldBe TODAY
                val rule = f.rulesOf(loan.meta.id).single()
                rule.meta.isDeleted shouldBe false
                rule.status shouldBe RuleStatus.CANCELLED
                rule.copy(meta = ruleBefore.meta) shouldBe ruleBefore
                f.loanSchedules.scheduleOf(loan.meta.id) shouldBe rule
                f.trail.shouldHaveAudited("loan", loan.meta.id.value, AuditAction.RESTORE)
                f.trail.shouldHaveAudited("recurring_rule", rule.meta.id.value, AuditAction.RESTORE)
            }

            test("restores the loan's deleted EMI rule and none of another loan's") {
                val f = seeded()
                val loan = f.loanSchedules.create(aLoanDraft(), f.aSchedule(), null, TODAY)
                val other = f.loanSchedules.create(aLoanDraft(lender = "SBI"), f.aSchedule(), null, TODAY)
                f.loanSchedules.delete(loan.meta.id)
                f.loanSchedules.delete(other.meta.id)

                f.loanSchedules.restore(loan.meta.id)

                f
                    .rulesOf(loan.meta.id)
                    .single()
                    .meta.isDeleted shouldBe false
                f
                    .rulesOf(other.meta.id)
                    .single()
                    .meta.isDeleted shouldBe true
            }

            test("restore is exact: every deleted EMI rule of the loan comes back, though the app never has two") {
                // Not a supported state: create refuses a second live rule and a deleted loan takes no new one, so
                // a loan has at most one deleted rule through the app. This only pins that the loop restores each.
                val f = seeded()
                val loan = f.loanSchedules.create(aLoanDraft(), f.aSchedule(), null, TODAY)
                val first = f.rulesOf(loan.meta.id).single()
                f.emiRules.delete(first)
                val second = f.emiRules.create(f.kit.loans.get(loan.meta.id)!!, f.aSchedule(RuleMode.AUTO), TODAY)
                f.loanSchedules.delete(loan.meta.id)

                f.loanSchedules.restore(loan.meta.id)

                f.rulesOf(loan.meta.id).map { it.meta.id to it.meta.isDeleted }.toSet() shouldBe
                    setOf(first.meta.id to false, second.meta.id to false)
            }

            test("a loan with no schedule is restored") {
                val f = seeded()
                val loan = f.loanSchedules.create(aLoanDraft(), null, null, TODAY)
                f.loanSchedules.delete(loan.meta.id)

                f.loanSchedules
                    .restore(loan.meta.id)
                    .meta.isDeleted shouldBe false
                f.stored().shouldBeEmpty()
            }

            test("restoring a loan that is not deleted writes nothing, and an unknown loan is not found") {
                val f = seeded()
                val loan = f.loanSchedules.create(aLoanDraft(), f.aSchedule(), null, TODAY)

                f.shouldWriteNothing { f.loanSchedules.restore(loan.meta.id) }
                f.shouldRefuseAll<LedgerError.NotFound> { f.loanSchedules.restore(LoanId("ghost")) }
            }
        }

        context("each call is one transaction: a rule write that fails after the loan was written leaves nothing") {
            /** The service over a rule store that can be made to fail, and the loan it was set up with. */
            class Armed(
                val f: RecurringFixture,
                val rules: FailingRuleWrites,
                val service: LoanScheduleService,
            ) {
                fun arm() {
                    rules.armed = true
                }

                fun disarm() {
                    rules.armed = false
                }
            }

            suspend fun armed(): Armed {
                val f = seeded()
                val rules = FailingRuleWrites(f.ruleRepository)
                val writer =
                    EmiRuleWriter(
                        f.kit.writer,
                        RecurringStores(rules, f.occurrenceRepository),
                        f.templateCheck,
                        f.kit.categoryRepository,
                        f.kit.ids,
                    )
                return Armed(
                    f,
                    rules,
                    LoanScheduleService(f.kit.store, f.kit.loans, f.kit.loanLinks, f.serviceWith(rules), writer),
                )
            }

            test("create: the loan is not left behind, and a retry writes one loan and one rule") {
                val a = armed()
                a.arm()

                a.f.shouldRefuseAll<IllegalStateException> {
                    a.service.create(
                        aLoanDraft(),
                        a.f.aSchedule(),
                        null,
                        TODAY,
                    )
                }
                a.disarm()
                val loan = a.service.create(aLoanDraft(), a.f.aSchedule(), null, TODAY)

                a.f.kit.loanRepository
                    .all()
                    .map { it.meta.id } shouldBe listOf(loan.meta.id)
                a.f.rulesOf(loan.meta.id).size shouldBe 1
            }

            test("edit: the loan keeps its old EMI amount") {
                val a = armed()
                val loan = a.service.create(aLoanDraft(), a.f.aSchedule(), null, TODAY)
                val edit = LoanEdit(loan.lender, null, null, Paise(50_000_00), loan.tenureMonths, null, null)
                a.arm()

                a.f.shouldRefuseAll<IllegalStateException> { a.service.edit(loan.meta.id, edit, a.f.aSchedule()) }
                a.disarm()
                a.service.edit(loan.meta.id, edit, a.f.aSchedule()).emiAmount shouldBe Paise(50_000_00)
            }

            test("close: the loan stays open") {
                val a = armed()
                val loan = a.service.create(aLoanDraft(), a.f.aSchedule(), null, TODAY)
                a.arm()

                a.f.shouldRefuseAll<IllegalStateException> { a.service.close(loan.meta.id, TODAY) }
                a.disarm()
                a.service.close(loan.meta.id, TODAY).closedOn shouldBe TODAY
            }

            test("reopen: the loan stays closed and no date is recorded as skipped") {
                val a = armed()
                val loan = a.service.create(june(), a.f.aSchedule(), null, CREATED_ON)
                a.service.close(loan.meta.id, day(2026, 7, 20))
                a.arm()

                a.f.shouldRefuseAll<IllegalStateException> { a.service.reopen(loan.meta.id, day(2026, 11, 20)) }
                a.disarm()
                a.service.reopen(loan.meta.id, day(2026, 11, 20)).closedOn shouldBe null
                a.f.storedOccurrences().size shouldBe 4
            }

            test("delete: the loan stays live") {
                val a = armed()
                val loan = a.service.create(aLoanDraft(), a.f.aSchedule(), null, TODAY)
                a.arm()

                a.f.shouldRefuseAll<IllegalStateException> { a.service.delete(loan.meta.id) }
                a.disarm()
                a.service
                    .delete(loan.meta.id)
                    .meta.isDeleted shouldBe true
            }

            test("restore: the loan stays deleted") {
                val a = armed()
                val loan = a.service.create(aLoanDraft(), a.f.aSchedule(), null, TODAY)
                a.service.delete(loan.meta.id)
                a.arm()

                a.f.shouldRefuseAll<IllegalStateException> { a.service.restore(loan.meta.id) }
                a.disarm()
                a.service
                    .restore(loan.meta.id)
                    .meta.isDeleted shouldBe false
            }
        }
    })
