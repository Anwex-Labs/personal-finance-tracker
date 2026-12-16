package dev.imagh.pft.app.data

import dev.imagh.pft.app.data.QueryWorld.Companion.ist
import dev.imagh.pft.app.data.QueryWorld.Companion.rs
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.runSuspending
import dev.imagh.pft.budget.BudgetCounting
import dev.imagh.pft.budget.BudgetDraft
import dev.imagh.pft.budget.period.BudgetSchedule
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.loan.LoanDraft
import dev.imagh.pft.ledger.transaction.LineDraft
import dev.imagh.pft.ledger.transaction.TransactionDraft
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.TransactionWithLines
import dev.imagh.pft.money.Paise
import io.kotest.matchers.shouldBe
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/**
 * The loan reads through the real stack (slice F4): `AppServices.loanOverview` over Room, so a loan's EMIs and its
 * converted purchase come back through the `linkedToLoan` join with their budget assignments filled, newest first,
 * and progress counts only the live EMIs.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RoomLoanOverviewTest {
    private val database = TestDatabase.create()
    private val kit = RoomTestKit(database)
    private val w = QueryWorld(kit)

    @After
    fun closeDatabase() = database.close()

    private suspend fun budget(): BudgetId =
        kit.budgets
            .create(
                BudgetDraft(
                    "Phone",
                    BudgetSchedule(PeriodType.NONE, LocalDate.of(2026, 11, 1)),
                    Paise(rs(50_000)),
                    BudgetCounting.Manual,
                ),
            ).meta.id

    private suspend fun newLoan(
        lender: String,
        tenureMonths: Int? = null,
    ) = kit.loans.create(
        LoanDraft(
            lender,
            emiAmount = Paise(rs(2_500)),
            firstEmiDate = LocalDate.of(2026, 12, 5),
            tenureMonths = tenureMonths,
        ),
    )

    private suspend fun spend(
        day: Int,
        amount: Long,
        budgets: Set<BudgetId>,
    ): TransactionWithLines =
        kit.transactions.create(
            TransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Paise(amount),
                occurredAt = ist(2026, 11, day),
                accountId = w.bank.meta.id,
                title = "Spend",
                lines = listOf(LineDraft(amount = Paise(amount), categoryId = null)),
                budgetIds = budgets,
            ),
        )

    @Test
    fun `detail reads the EMIs and the converted purchase with their budgets, and progress counts live EMIs only`() =
        runSuspending {
            w.start()
            val phone = budget()
            val loan = newLoan("HDFC Bank", tenureMonths = 12)
            val older = spend(day = 3, amount = rs(2_500), budgets = setOf(phone))
            val newer = spend(day = 9, amount = rs(2_500), budgets = emptySet())
            val dropped = spend(day = 6, amount = rs(2_500), budgets = setOf(phone))
            val purchase = spend(day = 1, amount = rs(30_000), budgets = setOf(phone))
            listOf(older, newer, dropped).forEach { kit.loanLinks.linkEmi(it.transaction.meta.id, loan.meta.id) }
            kit.loanLinks.markConverted(purchase.transaction.meta.id, loan.meta.id)
            kit.transactions.delete(dropped.transaction.meta.id)

            val detail = kit.loanOverview.detail(loan.meta.id)!!

            detail.emis.map { it.meta.id } shouldBe listOf(newer.transaction.meta.id, older.transaction.meta.id)
            detail.emis.map { it.budgetIds } shouldBe listOf(emptySet(), setOf(phone))
            detail.emiCount shouldBe 2
            detail.converted.map { it.meta.id } shouldBe listOf(purchase.transaction.meta.id)
            detail.converted.single().budgetIds shouldBe setOf(phone)
            detail.progress.paidCount shouldBe 2
            detail.progress.paidInApp shouldBe Paise(rs(5_000))
            detail.progress.leftCount shouldBe 10
        }

    @Test
    fun `lists reads each loan's progress, and a deleted loan has no detail`() =
        runSuspending {
            w.start()
            val kept = newLoan("Axis Bank")
            val gone = newLoan("HDFC Bank")
            val emi = spend(day = 3, amount = rs(1_000), budgets = emptySet())
            kit.loanLinks.linkEmi(emi.transaction.meta.id, kept.meta.id)
            kit.loans.delete(gone.meta.id)

            val lists = kit.loanOverview.lists()

            lists.open.map { it.loan.meta.id } shouldBe listOf(kept.meta.id)
            lists.open
                .single()
                .progress.paidCount shouldBe 1
            lists.closed shouldBe emptyList()
            kit.loanOverview.detail(gone.meta.id) shouldBe null
        }
}
