package dev.imagh.pft.ledger.loan

import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.transaction.LedgerTransaction
import dev.imagh.pft.ledger.transaction.TransactionFixture
import dev.imagh.pft.money.Paise
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import java.time.Duration

/**
 * The loan reads (plan FD8) over the real ledger services: what the list and the detail hold, in which order, and
 * that a read writes nothing. Progress counts only live linked expenses, so a deleted EMI drops out and a restored
 * one returns.
 */
class LoanOverviewTest :
    FunSpec({
        /** A started fixture; every test reads through the kit's [LoanOverview]. */
        suspend fun started() = TransactionFixture().start()

        /** The loans' ids in order, to compare an order without comparing whole loans. */
        fun List<LoanSummary>.ids() = map { it.loan.meta.id }

        /** An expense of [amount] paise that happened [daysAfter] days after the fixture's start, linked as an EMI. */
        suspend fun TransactionFixture.emi(
            loan: Loan,
            daysAfter: Long,
            amount: Long = 50_000,
        ): LedgerTransaction {
            val at = TransactionFixture.OCCURRED.plus(Duration.ofDays(daysAfter))
            val saved = service.create(draft(amount = amount).copy(occurredAt = at))
            return kit.loanLinks.linkEmi(saved.transaction.meta.id, loan.meta.id)
        }

        /** A purchase of [amount] paise [daysAfter] days after the start, converted into [loan]. */
        suspend fun TransactionFixture.converted(
            loan: Loan,
            daysAfter: Long,
            amount: Long = 8_000_000,
        ): LedgerTransaction {
            val at = TransactionFixture.OCCURRED.plus(Duration.ofDays(daysAfter))
            val saved = service.create(draft(amount = amount, title = "Phone").copy(occurredAt = at))
            return kit.loanLinks.markConverted(saved.transaction.meta.id, loan.meta.id)
        }

        fun List<LedgerTransaction>.ids() = map { it.meta.id }

        context("lists") {
            test("is empty with no loans") {
                val f = started()

                val lists = f.kit.loanOverview.lists()

                lists.open.shouldBeEmpty()
                lists.closed.shouldBeEmpty()
            }

            test("puts open and closed loans in their sections, each with its own progress") {
                val f = started()
                val open = f.kit.loans.create(aDraft(name = "Home loan", emisBeforeTracking = 3))
                val closed = f.kit.loans.create(aDraft(name = "Car loan", tenureMonths = 12))
                f.emi(open, 1)
                f.emi(open, 2, amount = 70_000)
                f.emi(closed, 3)
                val closedNow = f.kit.loans.close(closed.meta.id, day(2026, 12, 1))

                val lists = f.kit.loanOverview.lists()

                lists.open.ids() shouldBe listOf(open.meta.id)
                lists.closed.ids() shouldBe listOf(closed.meta.id)
                lists.closed.single().loan shouldBe closedNow
                with(lists.open.single().progress) {
                    paidCount shouldBe 5
                    paidInApp shouldBe Paise(120_000)
                }
                with(lists.closed.single().progress) {
                    paidCount shouldBe 1
                    paidInApp shouldBe Paise(50_000)
                    leftCount shouldBe 11
                }
            }

            test("orders each section by name ignoring case, then id; a lender stands in for a missing name") {
                val f = started()
                val zulu = f.kit.loans.create(aDraft(name = "zulu"))
                val bike = f.kit.loans.create(aDraft(name = "Bike"))
                val axis = f.kit.loans.create(aDraft(lender = "axis Bank", name = null))
                val homeUpper = f.kit.loans.create(aDraft(name = "Home"))
                val homeLower = f.kit.loans.create(aDraft(name = "home"))
                val tiedById = listOf(homeUpper, homeLower).sortedBy { it.meta.id.value }.map { it.meta.id }

                f.kit.loanOverview
                    .lists()
                    .open
                    .ids() shouldBe
                    listOf(axis.meta.id, bike.meta.id) + tiedById + listOf(zulu.meta.id)

                // The closed section follows the same order.
                listOf(zulu, bike, axis, homeUpper, homeLower).forEach {
                    f.kit.loans.close(it.meta.id, day(2026, 12, 1))
                }
                val lists = f.kit.loanOverview.lists()
                lists.open.shouldBeEmpty()
                lists.closed.ids() shouldBe listOf(axis.meta.id, bike.meta.id) + tiedById + listOf(zulu.meta.id)
            }

            test("leaves out a deleted loan, and a restored one returns in its section") {
                val f = started()
                val kept = f.kit.loans.create(aDraft(name = "Kept"))
                val gone = f.kit.loans.create(aDraft(name = "Gone"))
                f.kit.loans.delete(gone.meta.id)

                f.kit.loanOverview
                    .lists()
                    .open
                    .ids() shouldBe listOf(kept.meta.id)

                f.kit.loans.restore(gone.meta.id)
                f.kit.loanOverview
                    .lists()
                    .open
                    .ids() shouldBe listOf(gone.meta.id, kept.meta.id)
            }

            test("a loan with no tenure has progress without the tenure parts") {
                val f = started()
                val open = f.kit.loans.create(aDraft(tenureMonths = null, emisBeforeTracking = 2))
                f.emi(open, 1)

                with(
                    f.kit.loanOverview
                        .lists()
                        .open
                        .single()
                        .progress,
                ) {
                    paidCount shouldBe 3
                    leftCount shouldBe null
                    progressBps shouldBe null
                    allPaid shouldBe false
                }
            }

            test("an EMI of one loan is not counted for another") {
                val f = started()
                val a = f.kit.loans.create(aDraft(name = "A"))
                val b = f.kit.loans.create(aDraft(name = "B"))
                f.emi(a, 1)
                f.emi(a, 2)
                f.converted(b, 3)

                val byId =
                    f.kit.loanOverview
                        .lists()
                        .open
                        .associateBy { it.loan.meta.id }

                byId.getValue(a.meta.id).progress.paidCount shouldBe 2
                byId.getValue(b.meta.id).progress.paidCount shouldBe 0
                byId.getValue(b.meta.id).progress.paidInApp shouldBe Paise.ZERO
            }
        }

        context("detail") {
            test("holds the loan, its progress, its EMIs newest first and the count") {
                val f = started()
                val loan = f.kit.loans.create(aDraft(emisBeforeTracking = 1))
                val older = f.emi(loan, 1)
                val newest = f.emi(loan, 9, amount = 70_000)
                val middle = f.emi(loan, 5)

                val detail = f.kit.loanOverview.detail(loan.meta.id)!!

                detail.loan shouldBe loan
                detail.emis shouldBe listOf(newest, middle, older)
                detail.emiCount shouldBe 3
                detail.converted.shouldBeEmpty()
                detail.progress shouldBe LoanProgress.of(loan, listOf(newest, middle, older))
                detail.progress.paidCount shouldBe 4
                detail.progress.paidInApp shouldBe Paise(170_000)
            }

            test("lists only the newest 24 EMIs but counts and totals all of them") {
                val f = started()
                val loan = f.kit.loans.create(aDraft(tenureMonths = 100))
                // Written in a scrambled order, so the list's order is not the order they were saved in.
                val written = (0L until 30L).map { (it * 7) % 30 }.map { f.emi(loan, it) }
                val newestFirst = written.sortedByDescending { it.occurredAt }

                val detail = f.kit.loanOverview.detail(loan.meta.id)!!

                detail.emis.size shouldBe LoanLimits.DETAIL_ROWS
                detail.emis shouldBe newestFirst.take(24)
                detail.emis.first().occurredAt shouldBe TransactionFixture.OCCURRED.plus(Duration.ofDays(29))
                detail.emis.last().occurredAt shouldBe TransactionFixture.OCCURRED.plus(Duration.ofDays(6))
                detail.emiCount shouldBe 30
                detail.progress.paidCount shouldBe 30
                detail.progress.paidInApp shouldBe Paise(30 * 50_000L)
            }

            test("exactly 24 EMIs are all listed") {
                val f = started()
                val loan = f.kit.loans.create(aDraft())
                (0L until 24L).forEach { f.emi(loan, it) }

                val detail = f.kit.loanOverview.detail(loan.meta.id)!!

                detail.emis.size shouldBe 24
                detail.emiCount shouldBe 24
            }

            test("EMIs paid at the same moment are ordered by transaction id, ascending") {
                val f = started()
                val loan = f.kit.loans.create(aDraft())
                val first = f.emi(loan, 4)
                val second = f.emi(loan, 4)
                val third = f.emi(loan, 4)
                val earlier = f.emi(loan, 2)

                val emis =
                    f.kit.loanOverview
                        .detail(loan.meta.id)!!
                        .emis

                emis.ids() shouldBe
                    listOf(first, second, third).map { it.meta.id }.sortedBy { it.value } + earlier.meta.id
            }

            test("a converted purchase is listed apart: not in the EMIs, the count or the progress") {
                val f = started()
                val loan = f.kit.loans.create(aDraft(emisBeforeTracking = 0))
                val emi = f.emi(loan, 3)
                val purchase = f.converted(loan, 1)

                val detail = f.kit.loanOverview.detail(loan.meta.id)!!

                detail.converted shouldBe listOf(purchase)
                detail.emis shouldBe listOf(emi)
                detail.emiCount shouldBe 1
                detail.progress.paidCount shouldBe 1
                detail.progress.paidInApp shouldBe emi.amount
            }

            test("converted purchases are newest first, equal moments by id ascending, and only this loan's") {
                val f = started()
                val loan = f.kit.loans.create(aDraft(name = "Mine"))
                val other = f.kit.loans.create(aDraft(name = "Other"))
                val old = f.converted(loan, 1)
                val tiedA = f.converted(loan, 6)
                val tiedB = f.converted(loan, 6)
                f.converted(other, 8)

                val converted =
                    f.kit.loanOverview
                        .detail(loan.meta.id)!!
                        .converted

                converted.ids() shouldBe listOf(tiedA, tiedB).map { it.meta.id }.sortedBy { it.value } + old.meta.id
            }

            test("a deleted EMI drops out of the list, the count and the progress, and a restored one returns") {
                val f = started()
                val loan = f.kit.loans.create(aDraft())
                val kept = f.emi(loan, 1)
                val dropped = f.emi(loan, 2, amount = 70_000)

                f.service.delete(dropped.meta.id)
                val without = f.kit.loanOverview.detail(loan.meta.id)!!

                without.emis shouldBe listOf(kept)
                without.emiCount shouldBe 1
                without.progress.paidCount shouldBe 1
                without.progress.paidInApp shouldBe Paise(50_000)

                f.service.restore(dropped.meta.id)
                val restored = f.service.get(dropped.meta.id)!!.transaction
                val back = f.kit.loanOverview.detail(loan.meta.id)!!

                back.emis shouldBe listOf(restored, kept)
                back.emiCount shouldBe 2
                back.progress.paidCount shouldBe 2
                back.progress.paidInApp shouldBe Paise(120_000)
            }

            test("a deleted converted purchase drops out, and returns when restored") {
                val f = started()
                val loan = f.kit.loans.create(aDraft())
                val purchase = f.converted(loan, 1)

                f.service.delete(purchase.meta.id)
                f.kit.loanOverview
                    .detail(loan.meta.id)!!
                    .converted
                    .shouldBeEmpty()

                f.service.restore(purchase.meta.id)
                f.kit.loanOverview
                    .detail(loan.meta.id)!!
                    .converted
                    .ids() shouldBe listOf(purchase.meta.id)
            }

            test("an unlinked transaction leaves the detail") {
                val f = started()
                val loan = f.kit.loans.create(aDraft())
                val emi = f.emi(loan, 1)
                f.kit.loanLinks.unlink(emi.meta.id)

                val detail = f.kit.loanOverview.detail(loan.meta.id)!!

                detail.emis.shouldBeEmpty()
                detail.emiCount shouldBe 0
                detail.progress.paidCount shouldBe 0
            }

            test("a closed loan has a detail; a loan with no tenure has no tenure parts") {
                val f = started()
                val loan = f.kit.loans.create(aDraft(tenureMonths = null))
                f.emi(loan, 1)
                val closed = f.kit.loans.close(loan.meta.id, day(2026, 12, 1))

                val detail = f.kit.loanOverview.detail(loan.meta.id)!!

                detail.loan shouldBe closed
                detail.progress.paidCount shouldBe 1
                detail.progress.leftCount shouldBe null
            }

            test("is null for an unknown loan") {
                val f = started()
                f.kit.loans.create(aDraft())

                f.kit.loanOverview.detail(LoanId("no-such-loan")) shouldBe null
            }

            test("is null for a deleted loan, whose EMIs stay; a restored loan has its detail again") {
                val f = started()
                val loan = f.kit.loans.create(aDraft())
                val emi = f.emi(loan, 1)

                f.kit.loans.delete(loan.meta.id)

                f.kit.loanOverview.detail(loan.meta.id) shouldBe null
                f.kit.transactionRepository
                    .get(emi.meta.id)!!
                    .loanId shouldBe loan.meta.id

                f.kit.loans.restore(loan.meta.id)
                f.kit.loanOverview
                    .detail(loan.meta.id)!!
                    .emis
                    .ids() shouldBe listOf(emi.meta.id)
            }
        }

        context("a read writes nothing") {
            test("neither lists nor detail changes a row or adds an audit entry") {
                val f = started()
                val loan = f.kit.loans.create(aDraft(name = "Home"))
                val closed = f.kit.loans.create(aDraft(name = "Car"))
                f.kit.loans.close(closed.meta.id, day(2026, 12, 1))
                f.emi(loan, 1)
                f.converted(loan, 2)
                val loans = f.kit.loanRepository.all()
                val transactions = f.storedTransactions()
                val lines = f.storedLines()
                val entries = f.trail.toList()

                f.kit.loanOverview.lists()
                f.kit.loanOverview.detail(loan.meta.id)
                f.kit.loanOverview.detail(LoanId("no-such-loan"))

                f.kit.loanRepository.all() shouldBe loans
                f.storedTransactions() shouldBe transactions
                f.storedLines() shouldBe lines
                f.trail.toList() shouldBe entries
            }
        }
    })
