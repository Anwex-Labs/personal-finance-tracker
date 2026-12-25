package dev.imagh.pft.ledger.loan

import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.audit.AuditSource
import dev.imagh.pft.ledger.audit.FieldChange
import dev.imagh.pft.ledger.goal.aGoalDraft
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.ledger.matchers.shouldHaveAudited
import dev.imagh.pft.ledger.transaction.LedgerTransaction
import dev.imagh.pft.ledger.transaction.TransactionFixture
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.TransactionWithLines
import dev.imagh.pft.ledger.transaction.shouldRefuse
import dev.imagh.pft.ledger.validation.LedgerError
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import java.time.Duration

/**
 * Linking a transaction to a loan as an EMI or as the purchase converted into it, and unlinking it (plan FD5),
 * over the real transaction service. Every refusal leaves every transaction, line and audit entry as it was; every
 * link leaves the amount, the lines and the payment facts as they were.
 */
class LoanLinksTest :
    FunSpec({
        /** A started fixture with a split-free expense (a "Grocer" of Rs 500) and an open loan. */
        suspend fun started(): Triple<TransactionFixture, TransactionWithLines, Loan> {
            val f = TransactionFixture().start()
            val expense = f.service.create(f.draft(tagIds = setOf(f.travel.meta.id)))
            val loan = f.kit.loans.create(aDraft())
            f.kit.clock.advance(Duration.ofMinutes(5))
            return Triple(f, expense, loan)
        }

        fun TransactionWithLines.id() = transaction.meta.id

        /** What a link may change: the two link fields and the update time. */
        fun LedgerTransaction.withoutLinks() = copy(loanId = null, neutralisedByLoanId = null)

        suspend fun TransactionFixture.shouldBeOnlyLinked(
            before: TransactionWithLines,
            after: LedgerTransaction,
        ) {
            storedLines() shouldBe before.lines
            storedTransactions() shouldBe listOf(after)
            after.withoutLinks().copy(meta = before.transaction.meta) shouldBe before.transaction.withoutLinks()
        }

        context("linkEmi") {
            test("sets loan_id in one audited UPDATE of the transaction, attributed to the caller") {
                val (f, expense, loan) = started()
                val before = f.trail.size

                val linked = f.kit.loanLinks.linkEmi(expense.id(), loan.meta.id)

                linked.loanId shouldBe loan.meta.id
                linked.neutralisedByLoanId shouldBe null
                f.trail.drop(before) shouldHaveSize 1
                f.trail.shouldHaveAudited(
                    "ledger_transaction",
                    expense.id().value,
                    AuditAction.UPDATE,
                    changes = mapOf("loan_id" to FieldChange(null, loan.meta.id.value)),
                    userId = f.me.user.id,
                    deviceId = f.me.device.id,
                    source = AuditSource.MANUAL,
                )
                f.shouldBeOnlyLinked(expense, linked)
                f.service.get(expense.id())!!.transaction shouldBe linked
            }

            test("audits the given source, so an unattended link reads as RECURRING") {
                val (f, expense, loan) = started()

                f.kit.loanLinks.linkEmi(expense.id(), loan.meta.id, AuditSource.RECURRING)

                f.trail.last().source shouldBe AuditSource.RECURRING
            }

            test("the same link again is a no-op that writes nothing") {
                val (f, expense, loan) = started()
                val linked = f.kit.loanLinks.linkEmi(expense.id(), loan.meta.id)
                val rows = f.storedTransactions()
                val written = f.trail.toList()
                f.kit.clock.advance(Duration.ofMinutes(5))

                val again = f.kit.loanLinks.linkEmi(expense.id(), loan.meta.id, AuditSource.RECURRING)

                again shouldBe linked
                f.storedTransactions() shouldBe rows
                f.trail.toList() shouldBe written
            }

            test("to another loan moves the link in one UPDATE") {
                val (f, expense, loan) = started()
                val other = f.kit.loans.create(aDraft(lender = "ICICI"))
                f.kit.loanLinks.linkEmi(expense.id(), loan.meta.id)
                val before = f.trail.size

                val moved = f.kit.loanLinks.linkEmi(expense.id(), other.meta.id)

                moved.loanId shouldBe other.meta.id
                f.trail.drop(before) shouldHaveSize 1
                f.trail.last().changes shouldBe
                    mapOf("loan_id" to FieldChange(loan.meta.id.value, other.meta.id.value))
                f.shouldBeOnlyLinked(expense, moved)
            }

            test("works on a closed loan, for a last EMI recorded late") {
                val (f, expense, loan) = started()
                f.kit.loans.close(loan.meta.id, day(2026, 6, 1))

                val linked = f.kit.loanLinks.linkEmi(expense.id(), loan.meta.id)

                linked.loanId shouldBe loan.meta.id
            }

            test("a deleted loan is Deleted(loan) and nothing is written") {
                val (f, expense, loan) = started()
                f.kit.loans.delete(loan.meta.id)

                f
                    .shouldRefuse<LedgerError.Deleted> { f.kit.loanLinks.linkEmi(expense.id(), loan.meta.id) }
                    .what shouldBe "loan"
            }

            test("an unknown loan is NotFound(loan) and nothing is written") {
                val (f, expense, _) = started()

                f
                    .shouldRefuse<LedgerError.NotFound> { f.kit.loanLinks.linkEmi(expense.id(), LoanId("nope")) }
                    .what shouldBe "loan"
            }

            test("a transfer leg is IsTransfer and nothing is written") {
                val (f, _, loan) = started()
                val savings = f.newAccount("Savings")
                val transfer = f.transfers.create(f.transferDraft(f.account.meta.id, savings.meta.id))

                f.shouldRefuse<LedgerError.IsTransfer> { f.kit.loanLinks.linkEmi(transfer.out.id(), loan.meta.id) }
                f.shouldRefuse<LedgerError.IsTransfer> { f.kit.loanLinks.linkEmi(transfer.into.id(), loan.meta.id) }
            }

            test("an income is NotLinkable and nothing is written") {
                val (f, _, loan) = started()
                val income =
                    f.service.create(f.draft(type = TransactionType.INCOME, categoryId = f.salary.meta.id))

                f.shouldRefuse<LedgerError.NotLinkable> { f.kit.loanLinks.linkEmi(income.id(), loan.meta.id) }
            }

            test("a deleted transaction is Deleted and nothing is written") {
                val (f, expense, loan) = started()
                f.service.delete(expense.id())

                f.shouldRefuse<LedgerError.Deleted> { f.kit.loanLinks.linkEmi(expense.id(), loan.meta.id) }
            }

            test("an unknown transaction is NotFound and nothing is written") {
                val (f, _, loan) = started()

                f.shouldRefuse<LedgerError.NotFound> { f.kit.loanLinks.linkEmi(TransactionId("nope"), loan.meta.id) }
            }

            test("a converted purchase is LoanLinked and stays converted") {
                val (f, expense, loan) = started()
                val converted = f.kit.loanLinks.markConverted(expense.id(), loan.meta.id)
                val other = f.kit.loans.create(aDraft(lender = "ICICI"))

                f.shouldRefuse<LedgerError.LoanLinked> { f.kit.loanLinks.linkEmi(expense.id(), loan.meta.id) }
                f.shouldRefuse<LedgerError.LoanLinked> { f.kit.loanLinks.linkEmi(expense.id(), other.meta.id) }
                f.storedTransactions() shouldBe listOf(converted)
            }
        }

        context("the order the refusals are checked in") {
            test("an income or a transfer leg is refused as such even when the loan is deleted") {
                val (f, _, loan) = started()
                val savings = f.newAccount("Savings")
                val transfer = f.transfers.create(f.transferDraft(f.account.meta.id, savings.meta.id))
                val income =
                    f.service.create(f.draft(type = TransactionType.INCOME, categoryId = f.salary.meta.id))
                f.kit.loans.delete(loan.meta.id)

                f.shouldRefuse<LedgerError.NotLinkable> { f.kit.loanLinks.linkEmi(income.id(), loan.meta.id) }
                f.shouldRefuse<LedgerError.NotLinkable> { f.kit.loanLinks.markConverted(income.id(), loan.meta.id) }
                f.shouldRefuse<LedgerError.IsTransfer> { f.kit.loanLinks.linkEmi(transfer.out.id(), loan.meta.id) }
            }

            test("a deleted loan is refused before the opposite link is") {
                val (f, expense, loan) = started()
                val other = f.kit.loans.create(aDraft(lender = "ICICI"))
                val emi = f.kit.loanLinks.linkEmi(expense.id(), other.meta.id)
                f.kit.loans.delete(loan.meta.id)

                f
                    .shouldRefuse<LedgerError.Deleted> { f.kit.loanLinks.markConverted(expense.id(), loan.meta.id) }
                    .what shouldBe "loan"
                f.storedTransactions() shouldBe listOf(emi)
            }

            test("a deleted loan is refused before a conversion into it is called LoanLinked") {
                val (f, expense, loan) = started()
                val converted = f.kit.loanLinks.markConverted(expense.id(), loan.meta.id)
                f.kit.loans.delete(loan.meta.id)

                f
                    .shouldRefuse<LedgerError.Deleted> { f.kit.loanLinks.linkEmi(expense.id(), loan.meta.id) }
                    .what shouldBe "loan"
                f.storedTransactions() shouldBe listOf(converted)
            }
        }

        context("markConverted") {
            test("sets neutralised_by_loan_id in one audited UPDATE, leaving amount and lines as they are") {
                val (f, expense, loan) = started()
                val before = f.trail.size

                val converted = f.kit.loanLinks.markConverted(expense.id(), loan.meta.id)

                converted.neutralisedByLoanId shouldBe loan.meta.id
                converted.loanId shouldBe null
                f.trail.drop(before) shouldHaveSize 1
                f.trail.shouldHaveAudited(
                    "ledger_transaction",
                    expense.id().value,
                    AuditAction.UPDATE,
                    changes = mapOf("neutralised_by_loan_id" to FieldChange(null, loan.meta.id.value)),
                    userId = f.me.user.id,
                    deviceId = f.me.device.id,
                    source = AuditSource.MANUAL,
                )
                f.shouldBeOnlyLinked(expense, converted)
            }

            test("the same conversion again is a no-op that writes nothing") {
                val (f, expense, loan) = started()
                val converted = f.kit.loanLinks.markConverted(expense.id(), loan.meta.id)
                val rows = f.storedTransactions()
                val written = f.trail.toList()
                f.kit.clock.advance(Duration.ofMinutes(5))

                f.kit.loanLinks.markConverted(expense.id(), loan.meta.id) shouldBe converted

                f.storedTransactions() shouldBe rows
                f.trail.toList() shouldBe written
            }

            test("to another loan moves it in one UPDATE") {
                val (f, expense, loan) = started()
                val other = f.kit.loans.create(aDraft(lender = "ICICI"))
                f.kit.loanLinks.markConverted(expense.id(), loan.meta.id)
                val before = f.trail.size

                val moved = f.kit.loanLinks.markConverted(expense.id(), other.meta.id)

                moved.neutralisedByLoanId shouldBe other.meta.id
                f.trail.drop(before) shouldHaveSize 1
                f.trail.last().changes shouldBe
                    mapOf("neutralised_by_loan_id" to FieldChange(loan.meta.id.value, other.meta.id.value))
            }

            test("works on a closed loan") {
                val (f, expense, loan) = started()
                f.kit.loans.close(loan.meta.id, day(2026, 6, 1))

                f.kit.loanLinks
                    .markConverted(expense.id(), loan.meta.id)
                    .neutralisedByLoanId shouldBe loan.meta.id
            }

            test("a deleted loan is Deleted(loan) and an unknown one NotFound(loan)") {
                val (f, expense, loan) = started()
                f.kit.loans.delete(loan.meta.id)

                f
                    .shouldRefuse<LedgerError.Deleted> { f.kit.loanLinks.markConverted(expense.id(), loan.meta.id) }
                    .what shouldBe "loan"
                f
                    .shouldRefuse<LedgerError.NotFound> { f.kit.loanLinks.markConverted(expense.id(), LoanId("nope")) }
                    .what shouldBe "loan"
            }

            test("a transfer leg is IsTransfer, an income NotLinkable, a deleted or unknown transaction refused") {
                val (f, expense, loan) = started()
                val savings = f.newAccount("Savings")
                val transfer = f.transfers.create(f.transferDraft(f.account.meta.id, savings.meta.id))
                val income =
                    f.service.create(f.draft(type = TransactionType.INCOME, categoryId = f.salary.meta.id))
                f.service.delete(expense.id())

                f.shouldRefuse<LedgerError.IsTransfer> {
                    f.kit.loanLinks.markConverted(
                        transfer.out.id(),
                        loan.meta.id,
                    )
                }
                f.shouldRefuse<LedgerError.NotLinkable> { f.kit.loanLinks.markConverted(income.id(), loan.meta.id) }
                f.shouldRefuse<LedgerError.Deleted> { f.kit.loanLinks.markConverted(expense.id(), loan.meta.id) }
                f.shouldRefuse<LedgerError.NotFound> {
                    f.kit.loanLinks.markConverted(TransactionId("nope"), loan.meta.id)
                }
            }

            test("an EMI is LoanLinked and stays an EMI") {
                val (f, expense, loan) = started()
                val emi = f.kit.loanLinks.linkEmi(expense.id(), loan.meta.id)
                val other = f.kit.loans.create(aDraft(lender = "ICICI"))

                f.shouldRefuse<LedgerError.LoanLinked> { f.kit.loanLinks.markConverted(expense.id(), loan.meta.id) }
                f.shouldRefuse<LedgerError.LoanLinked> { f.kit.loanLinks.markConverted(expense.id(), other.meta.id) }
                f.storedTransactions() shouldBe listOf(emi)
            }

            test("a goal contribution is GoalLinked and is not converted") {
                val (f, expense, loan) = started()
                val goal = f.kit.goals.create(aGoalDraft())
                f.kit.goalLinks.link(expense.id(), goal.meta.id)

                val refusal =
                    f.shouldRefuse<LedgerError.GoalLinked> {
                        f.kit.loanLinks.markConverted(expense.id(), loan.meta.id)
                    }

                refusal.message shouldBe "Remove it from its goal first"
            }

            test("a goal contribution can still be an EMI, keeping its goal") {
                val (f, expense, loan) = started()
                val goal = f.kit.goals.create(aGoalDraft())
                f.kit.goalLinks.link(expense.id(), goal.meta.id)

                val emi = f.kit.loanLinks.linkEmi(expense.id(), loan.meta.id)

                emi.loanId shouldBe loan.meta.id
                emi.goalId shouldBe goal.meta.id
            }

            test("an EMI that is also a goal contribution is LoanLinked, the EMI check coming first") {
                val (f, expense, loan) = started()
                val goal = f.kit.goals.create(aGoalDraft())
                f.kit.goalLinks.link(expense.id(), goal.meta.id)
                f.kit.loanLinks.linkEmi(expense.id(), loan.meta.id)

                f.shouldRefuse<LedgerError.LoanLinked> { f.kit.loanLinks.markConverted(expense.id(), loan.meta.id) }
            }

            test("an expense removed from its goal can be converted") {
                val (f, expense, loan) = started()
                val goal = f.kit.goals.create(aGoalDraft())
                f.kit.goalLinks.link(expense.id(), goal.meta.id)
                f.kit.goalLinks.unlink(expense.id())

                f.kit.loanLinks
                    .markConverted(expense.id(), loan.meta.id)
                    .neutralisedByLoanId shouldBe loan.meta.id
            }
        }

        context("unlink") {
            test("clears an EMI link in one audited UPDATE") {
                val (f, expense, loan) = started()
                f.kit.loanLinks.linkEmi(expense.id(), loan.meta.id)
                val before = f.trail.size

                val freed = f.kit.loanLinks.unlink(expense.id())

                freed.loanId shouldBe null
                f.trail.drop(before) shouldHaveSize 1
                f.trail.last().changes shouldBe mapOf("loan_id" to FieldChange(loan.meta.id.value, null))
                f.trail.last().source shouldBe AuditSource.MANUAL
                f.shouldBeOnlyLinked(expense, freed)
                freed.withoutLinks().copy(meta = expense.transaction.meta) shouldBe expense.transaction
            }

            test("clears a conversion in one audited UPDATE") {
                val (f, expense, loan) = started()
                f.kit.loanLinks.markConverted(expense.id(), loan.meta.id)
                val before = f.trail.size

                val freed = f.kit.loanLinks.unlink(expense.id())

                freed.neutralisedByLoanId shouldBe null
                f.trail.drop(before) shouldHaveSize 1
                f.trail.last().changes shouldBe
                    mapOf("neutralised_by_loan_id" to FieldChange(loan.meta.id.value, null))
            }

            test("clears the link of a deleted loan, which stays on the transaction until then") {
                val (f, expense, loan) = started()
                f.kit.loanLinks.linkEmi(expense.id(), loan.meta.id)
                f.kit.loans.delete(loan.meta.id)
                f.service
                    .get(expense.id())!!
                    .transaction.loanId shouldBe loan.meta.id

                f.kit.loanLinks
                    .unlink(expense.id())
                    .loanId shouldBe null
            }

            test("an unlinked transaction is a no-op that writes nothing") {
                val (f, expense, _) = started()
                val rows = f.storedTransactions()
                val written = f.trail.toList()
                f.kit.clock.advance(Duration.ofMinutes(5))

                f.kit.loanLinks.unlink(expense.id()) shouldBe expense.transaction

                f.storedTransactions() shouldBe rows
                f.trail.toList() shouldBe written
            }

            test("a deleted or unknown transaction is refused and nothing is written") {
                val (f, expense, _) = started()
                f.service.delete(expense.id())

                f.shouldRefuse<LedgerError.Deleted> { f.kit.loanLinks.unlink(expense.id()) }
                f.shouldRefuse<LedgerError.NotFound> { f.kit.loanLinks.unlink(TransactionId("nope")) }
            }
        }

        context("emiCount") {
            test("counts the live EMIs of the loan only: not a converted purchase, a deleted EMI or another loan's") {
                val (f, first, loan) = started()
                val other = f.kit.loans.create(aDraft(lender = "ICICI"))
                val second = f.service.create(f.draft())
                val deleted = f.service.create(f.draft())
                val converted = f.service.create(f.draft())
                val elsewhere = f.service.create(f.draft())
                f.kit.loanLinks.linkEmi(first.id(), loan.meta.id)
                f.kit.loanLinks.linkEmi(second.id(), loan.meta.id)
                f.kit.loanLinks.linkEmi(deleted.id(), loan.meta.id)
                f.kit.loanLinks.markConverted(converted.id(), loan.meta.id)
                f.kit.loanLinks.linkEmi(elsewhere.id(), other.meta.id)
                f.service.delete(deleted.id())

                f.kit.loanLinks.emiCount(loan.meta.id) shouldBe 2
                f.kit.loanLinks.emiCount(other.meta.id) shouldBe 1
                f.kit.loanLinks.emiCount(
                    f.kit.loans
                        .create(aDraft(lender = "SBI"))
                        .meta.id,
                ) shouldBe 0
            }

            test("reads only: nothing is written") {
                val (f, expense, loan) = started()
                f.kit.loanLinks.linkEmi(expense.id(), loan.meta.id)
                val rows = f.storedTransactions()
                val written = f.trail.toList()

                f.kit.loanLinks.emiCount(loan.meta.id) shouldBe 1

                f.storedTransactions() shouldBe rows
                f.trail.toList() shouldBe written
            }
        }
    })
