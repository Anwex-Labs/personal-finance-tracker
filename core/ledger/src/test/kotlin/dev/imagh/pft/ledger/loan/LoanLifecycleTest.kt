package dev.imagh.pft.ledger.loan

import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.audit.FieldChange
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.matchers.shouldHaveAudited
import dev.imagh.pft.ledger.validation.LedgerError
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import java.time.Duration

/** Closing, reopening, deleting, restoring and reading a loan (plan FD3). */
class LoanLifecycleTest :
    FunSpec({
        context("close") {
            test("sets the closed-on date as one audited UPDATE") {
                val f = LoanFixture()
                val me = f.kit.initialise()
                val loan = f.created()
                f.kit.clock.advance(Duration.ofMinutes(5))

                val closed = f.service.close(loan.meta.id, day(2026, 6, 1))

                closed.closedOn shouldBe day(2026, 6, 1)
                closed.isClosed shouldBe true
                closed.meta.isArchived shouldBe false
                (closed.meta.updatedAt > loan.meta.updatedAt) shouldBe true
                f.stored() shouldBe listOf(closed)
                f.loanTrail() shouldHaveSize 2
                f.trail.shouldHaveAudited(
                    "loan",
                    loan.meta.id.value,
                    AuditAction.UPDATE,
                    changes = mapOf("closed_on" to FieldChange(null, "2026-06-01")),
                    userId = me.user.id,
                    deviceId = me.device.id,
                )
            }

            test("closing a closed loan again, on another day, is a no-op that keeps the first date") {
                val f = LoanFixture()
                f.kit.initialise()
                val loan = f.created()
                val closed = f.service.close(loan.meta.id, day(2026, 6, 1))
                val trailSize = f.trail.size

                val again = f.service.close(loan.meta.id, day(2026, 7, 9))

                again shouldBe closed
                again.closedOn shouldBe day(2026, 6, 1)
                f.stored() shouldBe listOf(closed)
                f.trail shouldHaveSize trailSize
            }

            test("a deleted loan cannot be closed and an unknown id is not found, writing nothing") {
                val f = LoanFixture()
                f.kit.initialise()
                val loan = f.created()
                f.service.delete(loan.meta.id)

                f
                    .shouldRefuse<LedgerError.Deleted> { f.service.close(loan.meta.id, day(2026, 6, 1)) }
                    .what shouldBe "loan"
                f
                    .shouldRefuse<LedgerError.NotFound> { f.service.close(LoanId("missing"), day(2026, 6, 1)) }
                    .what shouldBe "loan"
            }
        }

        context("reopen") {
            test("clears the closed-on date as one audited UPDATE") {
                val f = LoanFixture()
                f.kit.initialise()
                val loan = f.created()
                f.service.close(loan.meta.id, day(2026, 6, 1))

                val reopened = f.service.reopen(loan.meta.id)

                reopened.closedOn shouldBe null
                reopened.isClosed shouldBe false
                f.stored() shouldBe listOf(reopened)
                f.loanTrail() shouldHaveSize 3
                f.trail.shouldHaveAudited(
                    "loan",
                    loan.meta.id.value,
                    AuditAction.UPDATE,
                    changes = mapOf("closed_on" to FieldChange("2026-06-01", null)),
                )
            }

            test("reopening an open loan is a no-op") {
                val f = LoanFixture()
                f.kit.initialise()
                val loan = f.created()
                val trailSize = f.trail.size

                f.service.reopen(loan.meta.id) shouldBe loan

                f.stored() shouldBe listOf(loan)
                f.trail shouldHaveSize trailSize
            }

            test("a deleted loan cannot be reopened, writing nothing") {
                val f = LoanFixture()
                f.kit.initialise()
                val loan = f.created()
                f.service.close(loan.meta.id, day(2026, 6, 1))
                f.service.delete(loan.meta.id)

                f.shouldRefuse<LedgerError.Deleted> { f.service.reopen(loan.meta.id) }.what shouldBe "loan"
                f.shouldRefuse<LedgerError.NotFound> { f.service.reopen(LoanId("missing")) }.what shouldBe "loan"
            }
        }

        context("delete and restore") {
            test("delete is an audited tombstone that keeps the fields") {
                val f = LoanFixture()
                val me = f.kit.initialise()
                val loan = f.created(aDraft(name = "Home loan"))

                val deleted = f.service.delete(loan.meta.id)

                deleted.meta.isDeleted shouldBe true
                deleted.name shouldBe "Home loan"
                f.stored() shouldBe listOf(deleted)
                f.trail.shouldHaveAudited(
                    "loan",
                    loan.meta.id.value,
                    AuditAction.DELETE,
                    userId = me.user.id,
                    deviceId = me.device.id,
                )
            }

            test("deleting a deleted loan again is a no-op") {
                val f = LoanFixture()
                f.kit.initialise()
                val loan = f.created()
                val deleted = f.service.delete(loan.meta.id)
                val trailSize = f.trail.size

                f.service.delete(loan.meta.id) shouldBe deleted

                f.trail shouldHaveSize trailSize
            }

            test("restore brings it back audited, still closed if it was closed") {
                val f = LoanFixture()
                f.kit.initialise()
                val loan = f.created()
                f.service.close(loan.meta.id, day(2026, 6, 1))
                f.service.delete(loan.meta.id)

                val restored = f.service.restore(loan.meta.id)

                restored.meta.isDeleted shouldBe false
                restored.closedOn shouldBe day(2026, 6, 1)
                f.trail.shouldHaveAudited("loan", loan.meta.id.value, AuditAction.RESTORE)
            }

            test("restoring a loan that is not deleted is a no-op") {
                val f = LoanFixture()
                f.kit.initialise()
                val loan = f.created()
                val trailSize = f.trail.size

                f.service.restore(loan.meta.id) shouldBe loan

                f.trail shouldHaveSize trailSize
            }

            test("an unknown id is not found, for delete and restore, writing nothing") {
                val f = LoanFixture()
                f.kit.initialise()
                f.created()

                f.shouldRefuse<LedgerError.NotFound> { f.service.delete(LoanId("missing")) }.what shouldBe "loan"
                f.shouldRefuse<LedgerError.NotFound> { f.service.restore(LoanId("missing")) }.what shouldBe "loan"
            }
        }

        context("get") {
            test("returns a live loan, open or closed") {
                val f = LoanFixture()
                f.kit.initialise()
                val loan = f.created()
                f.service.get(loan.meta.id) shouldBe loan

                val closed = f.service.close(loan.meta.id, day(2026, 6, 1))
                f.service.get(loan.meta.id) shouldBe closed
            }

            test("returns null for a deleted loan and for an unknown id, and the restored one again") {
                val f = LoanFixture()
                f.kit.initialise()
                val loan = f.created()
                f.service.delete(loan.meta.id)

                f.service.get(loan.meta.id) shouldBe null
                f.service.get(LoanId("missing")) shouldBe null
                val restored = f.service.restore(loan.meta.id)
                f.service.get(loan.meta.id) shouldBe restored
            }
        }
    })
