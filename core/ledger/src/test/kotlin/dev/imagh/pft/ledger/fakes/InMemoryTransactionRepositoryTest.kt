package dev.imagh.pft.ledger.fakes

import dev.imagh.pft.ledger.loan.aDraft
import dev.imagh.pft.ledger.transaction.TransactionFixture
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import java.time.Duration

/** The fake's `linkedToLoan` honours the contract the Room implementation is held to (plan F3a). */
class InMemoryTransactionRepositoryTest :
    FunSpec({
        test("linkedToLoan holds the live EMIs and the converted purchase of that loan, and nothing else") {
            val f = TransactionFixture().start()
            val loan = f.kit.loans.create(aDraft())
            val other = f.kit.loans.create(aDraft(lender = "ICICI"))
            f.kit.clock.advance(Duration.ofMinutes(1))
            val assigned = f.budget("b1")
            val emi =
                f.service
                    .create(f.draft(title = "EMI 1", budgetIds = setOf(assigned)))
                    .transaction.meta.id
            val emi2 =
                f.service
                    .create(f.draft(title = "EMI 2"))
                    .transaction.meta.id
            val purchase =
                f.service
                    .create(f.draft(title = "Phone"))
                    .transaction.meta.id
            val ofOther =
                f.service
                    .create(f.draft(title = "Other EMI"))
                    .transaction.meta.id
            f.service.create(f.draft(title = "Unlinked"))
            val gone =
                f.service
                    .create(f.draft(title = "Deleted EMI"))
                    .transaction.meta.id
            listOf(emi, emi2, gone).forEach { f.kit.loanLinks.linkEmi(it, loan.meta.id) }
            f.kit.loanLinks.markConverted(purchase, loan.meta.id)
            f.kit.loanLinks.linkEmi(ofOther, other.meta.id)
            f.service.delete(gone)

            f.kit.transactionRepository
                .linkedToLoan(loan.meta.id)
                .map { it.meta.id } shouldContainExactlyInAnyOrder
                listOf(emi, emi2, purchase)

            // The fake holds the assignments on the row itself, so a read returns them (as Room's joined read does).
            f.kit.transactionRepository
                .linkedToLoan(loan.meta.id)
                .associate { it.meta.id to it.budgetIds }
                .getValue(emi) shouldBe setOf(assigned)

            f.service.restore(gone)
            f.kit.transactionRepository
                .linkedToLoan(loan.meta.id)
                .map { it.meta.id } shouldContainExactlyInAnyOrder
                listOf(emi, emi2, purchase, gone)

            f.kit.loanLinks.unlink(purchase)
            f.kit.transactionRepository
                .linkedToLoan(loan.meta.id)
                .map { it.meta.id } shouldContainExactlyInAnyOrder
                listOf(emi, emi2, gone)
        }

        test("linkedToLoan of a loan with nothing linked is empty") {
            val f = TransactionFixture().start()
            val loan = f.kit.loans.create(aDraft())
            f.service.create(f.draft())

            f.kit.transactionRepository
                .linkedToLoan(loan.meta.id)
                .shouldBeEmpty()
        }
    })
