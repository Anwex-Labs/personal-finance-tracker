package dev.imagh.pft.ledger.transaction

import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.ledger.loan.Loan
import dev.imagh.pft.ledger.loan.aDraft
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.money.Paise
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.time.Duration

/**
 * What [TransactionService] does with a transaction that is tied to a loan (plan FD4): an edit keeps the link and
 * may change everything else, but cannot make it an income; delete and restore leave the link alone. The
 * link is written by `LoanLinks` only.
 */
class TransactionServiceLoanGuardTest :
    FunSpec({
        /** How a saved expense is tied to a loan, for the two kinds of link. */
        val kinds =
            mapOf<String, suspend (TransactionFixture, TransactionId, Loan) -> LedgerTransaction>(
                "an EMI" to { f, id, loan -> f.kit.loanLinks.linkEmi(id, loan.meta.id) },
                "a converted purchase" to { f, id, loan -> f.kit.loanLinks.markConverted(id, loan.meta.id) },
            )

        fun linkOf(txn: LedgerTransaction): Pair<LoanId?, LoanId?> = txn.loanId to txn.neutralisedByLoanId

        suspend fun linked(
            kind: suspend (TransactionFixture, TransactionId, Loan) -> LedgerTransaction,
        ): Triple<TransactionFixture, TransactionWithLines, Loan> {
            val f = TransactionFixture().start()
            val saved = f.service.create(f.draft(tagIds = setOf(f.travel.meta.id)))
            val loan = f.kit.loans.create(aDraft())
            kind(f, saved.transaction.meta.id, loan)
            f.kit.clock.advance(Duration.ofMinutes(5))
            return Triple(f, f.service.get(saved.transaction.meta.id)!!, loan)
        }

        kinds.forEach { (name, kind) ->
            context(name) {
                test("an edit keeps the link while the amount, title and lines change") {
                    val (f, saved, _) = linked(kind)
                    val draft = f.draftOf(saved)
                    val first = draft.lines.single()

                    val edited =
                        f.service.edit(
                            saved.transaction.meta.id,
                            draft.copy(
                                amount = Paise(70_000),
                                title = "Market",
                                lines =
                                    listOf(
                                        first.copy(amount = Paise(40_000)),
                                        LineDraft(null, Paise(30_000), f.food.meta.id, emptySet(), null),
                                    ),
                            ),
                        )

                    edited.transaction.amount shouldBe Paise(70_000)
                    edited.transaction.title shouldBe "Market"
                    edited.lines.size shouldBe 2
                    linkOf(edited.transaction) shouldBe linkOf(saved.transaction)
                    linkOf(f.storedTransactions().single()) shouldBe linkOf(saved.transaction)
                }

                test("changing it to an income is LoanLinked and writes nothing") {
                    val (f, saved, _) = linked(kind)
                    val toIncome =
                        f.draftOf(saved).let {
                            it.copy(
                                type = TransactionType.INCOME,
                                lines = it.lines.map { line -> line.copy(categoryId = f.salary.meta.id) },
                            )
                        }

                    f.shouldRefuse<LedgerError.LoanLinked> { f.service.edit(saved.transaction.meta.id, toIncome) }
                }

                test("delete and restore keep the link") {
                    val (f, saved, _) = linked(kind)
                    val id = saved.transaction.meta.id

                    linkOf(f.service.delete(id)) shouldBe linkOf(saved.transaction)
                    linkOf(f.service.restore(id)) shouldBe linkOf(saved.transaction)
                    linkOf(f.service.get(id)!!.transaction) shouldBe linkOf(saved.transaction)
                }
            }
        }

        test("an unlinked expense still swaps to an income") {
            val f = TransactionFixture().start()
            val saved = f.service.create(f.draft())
            val toIncome =
                f.draftOf(saved).let {
                    it.copy(
                        type = TransactionType.INCOME,
                        lines = it.lines.map { line -> line.copy(categoryId = f.salary.meta.id) },
                    )
                }

            val edited = f.service.edit(saved.transaction.meta.id, toIncome)

            edited.transaction.type shouldBe TransactionType.INCOME
            edited.transaction.direction shouldBe Direction.IN
        }

        test("an income can be edited as an income when it was never linked") {
            val f = TransactionFixture().start()
            val saved = f.service.create(f.draft(type = TransactionType.INCOME, categoryId = f.salary.meta.id))

            f.service
                .edit(saved.transaction.meta.id, f.draftOf(saved).copy(title = "Pay"))
                .transaction.title shouldBe
                "Pay"
        }
    })
