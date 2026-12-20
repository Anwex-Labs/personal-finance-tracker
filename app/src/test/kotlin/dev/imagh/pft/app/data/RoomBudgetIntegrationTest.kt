package dev.imagh.pft.app.data

import dev.imagh.pft.app.data.QueryWorld.Companion.ist
import dev.imagh.pft.app.data.QueryWorld.Companion.rs
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.runSuspending
import dev.imagh.pft.budget.Budget
import dev.imagh.pft.budget.BudgetCounting
import dev.imagh.pft.budget.BudgetDraft
import dev.imagh.pft.budget.BudgetEdit
import dev.imagh.pft.budget.BudgetScope
import dev.imagh.pft.budget.period.BudgetPeriod
import dev.imagh.pft.budget.period.BudgetSchedule
import dev.imagh.pft.budget.period.PeriodCalculator
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.transaction.LineDraft
import dev.imagh.pft.ledger.transaction.TransactionDraft
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.TransferDraft
import dev.imagh.pft.money.Paise
import io.kotest.matchers.shouldBe
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

/**
 * Budget progress through the real stack (slice D D2c): real `TransactionService` writes, real Room reads
 * (`spendingBetween` over SQLCipher-free in-memory SQLite), `BudgetProgressService` counting in core, zone
 * `Asia/Kolkata`. Each test seeds the rows a naive count would wrongly include (a transfer, an income, a
 * tombstone, an expense on the wrong side of a month boundary or outside a MANUAL assignment).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RoomBudgetIntegrationTest {
    private val database = TestDatabase.create()
    private val kit = RoomTestKit(database)
    private val w = QueryWorld(kit)
    private val progress get() = kit.budgetProgress
    private val today = LocalDate.of(2026, 11, 15)
    private val november = BudgetPeriod(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30))

    @After
    fun closeDatabase() = database.close()

    private suspend fun mismatches() = database.transactionLineDao().breakdownMismatchCount()

    private fun monthly(anchor: LocalDate = LocalDate.of(2026, 11, 1)) = BudgetSchedule(PeriodType.MONTHLY, anchor)

    private suspend fun create(
        name: String,
        counting: BudgetCounting = BudgetCounting.Auto(),
        schedule: BudgetSchedule = monthly(),
        limit: Long = rs(8_000),
    ): Budget = kit.budgets.create(BudgetDraft(name, schedule, Paise(limit), counting))

    private suspend fun expense(
        at: Instant,
        vararg lines: LineDraft,
        budgets: Set<BudgetId>? = null,
    ) = kit.transactions
        .create(
            TransactionDraft(
                type = TransactionType.EXPENSE,
                amount = Paise(lines.sumOf { it.amount.value }),
                occurredAt = at,
                accountId = w.bank.meta.id,
                lines = lines.toList(),
                budgetIds = budgets,
            ),
        ).transaction

    private suspend fun spentBy(budget: Budget) =
        progress
            .overview(today, kit.zone)
            .single { it.budget.meta.id == budget.meta.id }
            .progress.spent.value

    @Test
    fun `a Groceries budget counts the expenses it covers and an itemised one by its Groceries line only`() =
        runSuspending {
            w.start()
            val groceries = create("Groceries", BudgetCounting.Auto(BudgetScope(setOf(w.groceries.meta.id))))
            expense(ist(2026, 11, 3), w.item(rs(500), w.groceries))
            expense(ist(2026, 11, 4), w.item(rs(1_200), w.groceries), w.item(rs(800), w.travel))
            expense(ist(2026, 11, 5), w.item(rs(300), w.dining))

            val summary = progress.overview(today, kit.zone).single()

            summary.budget.meta.id shouldBe groceries.meta.id
            summary.progress.period shouldBe november
            summary.progress.limit shouldBe Paise(rs(8_000))
            summary.progress.spent shouldBe Paise(rs(1_700))
            summary.progress.remaining shouldBe Paise(rs(6_300))
            mismatches() shouldBe 0
        }

    @Test
    fun `a deleted transaction drops out and a restored one comes back`() =
        runSuspending {
            w.start()
            val food = create("Everything")
            val gone = expense(ist(2026, 11, 3), w.item(rs(400)))
            expense(ist(2026, 11, 4), w.item(rs(100)))

            kit.transactions.delete(gone.meta.id)
            spentBy(food) shouldBe rs(100)

            kit.transactions.restore(gone.meta.id)
            spentBy(food) shouldBe rs(500)
        }

    @Test
    fun `an overall budget counts an itemised expense whole, and a transfer and an income never count`() =
        runSuspending {
            w.start()
            val all = create("Everything")
            expense(ist(2026, 11, 4), w.item(rs(1_200), w.groceries), w.item(rs(800)))
            w.earn(rs(5_000), ist(2026, 11, 4))
            kit.transfers.create(TransferDraft(w.bank.meta.id, w.savings.meta.id, Paise(rs(2_000)), ist(2026, 11, 5)))

            spentBy(all) shouldBe rs(2_000)
            mismatches() shouldBe 0
        }

    @Test
    fun `an expense belongs to the month of its date in the household's zone`() =
        runSuspending {
            w.start()
            val all = create("Everything")
            // Kolkata is 5h30 ahead of UTC: 00:00 on 1 Nov there is still 31 Oct in UTC, and 00:00 on 1 Dec there
            // is still 30 Nov in UTC. Only the Kolkata edges give November's rows.
            expense(ist(2026, 11, 1, 0, 0), w.item(rs(5)))
            expense(ist(2026, 11, 30, 23, 59), w.item(rs(10)))
            expense(ist(2026, 12, 1, 0, 0), w.item(rs(20)))
            expense(ist(2026, 10, 31, 23, 59), w.item(rs(40)))

            spentBy(all) shouldBe rs(15)
        }

    @Test
    fun `a MANUAL no-period budget counts exactly the two expenses assigned to it, whatever their categories`() =
        runSuspending {
            w.start()
            val goa =
                create(
                    "Goa trip",
                    BudgetCounting.Manual,
                    BudgetSchedule(PeriodType.NONE, LocalDate.of(2026, 11, 1)),
                )
            expense(ist(2026, 11, 2), w.item(rs(3_000), w.travel), budgets = setOf(goa.meta.id))
            expense(ist(2026, 11, 20), w.item(rs(450), w.dining), budgets = setOf(goa.meta.id))
            expense(ist(2026, 11, 3), w.item(rs(999), w.travel))
            expense(ist(2026, 11, 6), w.item(rs(77)), budgets = emptySet())

            val detail = progress.detail(goa.meta.id, PeriodCalculator.first(goa.schedule), today, kit.zone)

            detail.progress.spent shouldBe Paise(rs(3_450))
            detail.entries.size shouldBe 2
            detail.progress.dailyPace shouldBe null
            mismatches() shouldBe 0
        }

    @Test
    fun `detail and history read past periods with the limit each had`() =
        runSuspending {
            w.start()
            val food = create("Food", schedule = monthly(LocalDate.of(2026, 9, 1)), limit = rs(1_000))
            expense(ist(2026, 9, 10), w.item(rs(100)))
            expense(ist(2026, 10, 10), w.item(rs(200)))
            expense(ist(2026, 11, 10), w.item(rs(300)))
            kit.budgets.edit(
                food.meta.id,
                BudgetEdit(food.name, Paise(rs(2_000)), food.scope, food.alertThresholdBps),
                today,
            )

            val history = progress.history(food.meta.id, november, 6, kit.zone)

            history.map { it.period.start } shouldBe listOf(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 9, 1))
            history.map { it.progress.spent.value } shouldBe listOf(rs(200), rs(100))
            history.map { it.progress.limit.value } shouldBe listOf(rs(1_000), rs(1_000))
            progress.detail(food.meta.id, november, today, kit.zone).progress.limit shouldBe Paise(rs(2_000))
        }

    @Test
    fun `homeCards returns the pinned budgets in pin order`() =
        runSuspending {
            w.start()
            val first = create("Alpha")
            val second = create("Beta")
            expense(ist(2026, 11, 3), w.item(rs(50)))

            val cards = progress.homeCards(listOf(second.meta.id, first.meta.id), today, kit.zone)

            cards.map { it.budget.meta.id } shouldBe listOf(second.meta.id, first.meta.id)
            cards.map { it.progress.spent.value } shouldBe listOf(rs(50), rs(50))
        }

    @Test
    fun `an AUTO and a MANUAL budget both drop by a converted purchase and rise again after unlink`() =
        runSuspending {
            w.start()
            val auto = create("Groceries", BudgetCounting.Auto(BudgetScope(setOf(w.groceries.meta.id))))
            val manual =
                create("Goa trip", BudgetCounting.Manual, BudgetSchedule(PeriodType.NONE, LocalDate.of(2026, 11, 1)))
            val loan = w.newLoan()
            val purchase = expense(ist(2026, 11, 3), w.item(rs(5_000), w.groceries), budgets = setOf(manual.meta.id))
            val emi = expense(ist(2026, 11, 4), w.item(rs(700), w.groceries), budgets = setOf(manual.meta.id))
            expense(ist(2026, 11, 5), w.item(rs(100), w.groceries))
            spentBy(auto) shouldBe rs(5_800)
            spentBy(manual) shouldBe rs(5_700)

            kit.loanLinks.markConverted(purchase.meta.id, loan)
            kit.loanLinks.linkEmi(emi.meta.id, loan)

            spentBy(auto) shouldBe rs(800)
            spentBy(manual) shouldBe rs(700)

            kit.loanLinks.unlink(purchase.meta.id)

            spentBy(auto) shouldBe rs(5_800)
            spentBy(manual) shouldBe rs(5_700)
        }

    @Test
    fun `a converted purchase stays out of budgets, balance and totals after its loan is deleted`() =
        runSuspending {
            w.start()
            val auto = create("Groceries", BudgetCounting.Auto(BudgetScope(setOf(w.groceries.meta.id))))
            val manual =
                create("Goa trip", BudgetCounting.Manual, BudgetSchedule(PeriodType.NONE, LocalDate.of(2026, 11, 1)))
            val loan = w.newLoan()
            val purchase = expense(ist(2026, 11, 3), w.item(rs(5_000), w.groceries), budgets = setOf(manual.meta.id))
            val emi = expense(ist(2026, 11, 4), w.item(rs(700), w.groceries), budgets = setOf(manual.meta.id))
            kit.loanLinks.markConverted(purchase.meta.id, loan)
            kit.loanLinks.linkEmi(emi.meta.id, loan)
            val bankBefore = kit.transactionQueries.accountBalance(w.bank.meta.id)
            val expenseBefore = november().totals.expense
            bankBefore shouldBe Paise(rs(10_000 - 700))
            expenseBefore shouldBe Paise(rs(700))
            spentBy(auto) shouldBe rs(700)
            spentBy(manual) shouldBe rs(700)

            kit.loans.delete(loan)

            kit.transactionQueries.accountBalance(w.bank.meta.id) shouldBe bankBefore
            november().totals.expense shouldBe expenseBefore
            spentBy(auto) shouldBe rs(700)
            spentBy(manual) shouldBe rs(700)
        }

    private suspend fun november() = kit.transactionQueries.month(YearMonth.of(2026, 11), kit.zone)
}
