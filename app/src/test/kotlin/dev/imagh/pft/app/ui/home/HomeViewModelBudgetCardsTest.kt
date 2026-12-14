package dev.imagh.pft.app.ui.home

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import dev.imagh.pft.app.data.PftDatabase
import dev.imagh.pft.app.data.QueryWorld
import dev.imagh.pft.app.data.QueryWorld.Companion.ist
import dev.imagh.pft.app.data.QueryWorld.Companion.rs
import dev.imagh.pft.app.data.common.EpochMillis
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.app.ui.transactions.NameLookups
import dev.imagh.pft.app.ui.transactions.TransactionUndo
import dev.imagh.pft.budget.Budget
import dev.imagh.pft.budget.BudgetCounting
import dev.imagh.pft.budget.BudgetDraft
import dev.imagh.pft.budget.BudgetSettingKeys
import dev.imagh.pft.budget.BudgetStatus
import dev.imagh.pft.budget.period.BudgetSchedule
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.transaction.LineDraft
import dev.imagh.pft.ledger.transaction.TransactionDraft
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.tx.TransactionRunner
import dev.imagh.pft.money.Paise
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.Instant
import java.time.LocalDate

/**
 * Home's budget cards in [HomeViewModel] (plan D4f, BD17, §12 Q12) against real Room through the production
 * wiring: the pinned budgets in pin order with core's own figures, nothing for an unpinned budget, a skipped
 * unusable id, and one read in one transaction. "Now" is 2026-11-15 10:00 in `Asia/Kolkata`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HomeViewModelBudgetCardsTest {
    private val database: PftDatabase = TestDatabase.create()
    private val kit = RoomTestKit(database)
    private val world = QueryWorld(kit)
    private val services = AppServices(database, EpochMillis.clock())
    private val store = ViewModelStore()
    private val clock: () -> Clock = { Clock.fixed(ist(2026, 11, 15, 10), RoomTestKit.ZONE) }

    @After
    fun tearDown() {
        store.clear()
        database.close()
    }

    private fun loadedViewModel(): HomeViewModel =
        ViewModelProvider(store, HomeViewModel.factory(services, clock))[HomeViewModel::class.java]
            .also { vm -> awaitMain { vm.state.value.loaded } }

    private fun budget(
        name: String,
        limitRupees: Long,
        schedule: BudgetSchedule = BudgetSchedule(PeriodType.MONTHLY, LocalDate.of(2026, 11, 1)),
        counting: BudgetCounting = BudgetCounting.Auto(),
    ): Budget = runBlocking { kit.budgets.create(BudgetDraft(name, schedule, Paise(rs(limitRupees)), counting)) }

    private fun pin(vararg budgets: Budget) =
        runBlocking { budgets.forEach { kit.budgets.setShownOnHome(it.meta.id, true) } }

    private fun spend(
        rupees: Long,
        budgetIds: Set<dev.imagh.pft.ledger.ids.BudgetId>? = null,
    ) = runBlocking {
        kit.transactions.create(
            TransactionDraft(
                TransactionType.EXPENSE,
                Paise(rs(rupees)),
                Instant.parse("2026-11-10T06:30:00Z"),
                world.bank.meta.id,
                title = "Spend",
                lines = listOf(LineDraft(amount = Paise(rs(rupees)), categoryId = world.travel.meta.id)),
                budgetIds = budgetIds,
            ),
        )
    }

    private fun writeRaw(value: String) =
        runBlocking { services.settings.set(BudgetSettingKeys.HOME_BUDGET_IDS, value) }

    @Test
    fun `pinned budgets become cards in pin order with core's figures`() {
        runBlocking { world.start() }
        val groceries = budget("Groceries", 8_000)
        val trip = budget("Goa trip", 10_000)
        spend(5_100)
        pin(trip, groceries)

        val cards = loadedViewModel().state.value.budgetCards

        cards.map { it.budget.meta.id } shouldBe listOf(trip.meta.id, groceries.meta.id)
        val first = cards.first().progress
        first.spent shouldBe Paise(rs(5_100))
        first.limit shouldBe Paise(rs(10_000))
        first.remaining shouldBe Paise(rs(4_900))
        first.usedBps shouldBe 5_100
        cards.last().progress.usedBps shouldBe 6_375
    }

    @Test
    fun `an over budget card carries the over status and a remaining below zero`() {
        runBlocking { world.start() }
        val tight = budget("Tight", 8_000)
        spend(9_200)
        pin(tight)

        val card =
            loadedViewModel()
                .state.value.budgetCards
                .single()

        card.progress.status shouldBe BudgetStatus.OVER
        card.progress.remaining shouldBe Paise(rs(-1_200))
    }

    @Test
    fun `a no end budget and a manual budget are cards like any other`() {
        runBlocking { world.start() }
        val open = budget("Open", 5_000, BudgetSchedule(PeriodType.NONE, LocalDate.of(2026, 11, 3)))
        val manual = budget("Hand picked", 2_000, counting = BudgetCounting.Manual)
        spend(300, budgetIds = setOf(manual.meta.id))
        pin(open, manual)

        val cards = loadedViewModel().state.value.budgetCards

        cards.map { it.budget.name } shouldBe listOf("Open", "Hand picked")
        cards
            .first()
            .progress.period.endInclusive shouldBe null
        cards.last().progress.spent shouldBe Paise(rs(300))
    }

    @Test
    fun `with no pins there are no cards even though budgets exist`() {
        runBlocking { world.start() }
        budget("Groceries", 8_000)
        budget("Goa trip", 10_000)

        loadedViewModel().state.value.budgetCards shouldBe emptyList()
    }

    @Test
    fun `an unparsable, unknown, archived or deleted id is skipped and the rest keep their order`() {
        runBlocking { world.start() }
        val first = budget("First", 1_000)
        val archived = budget("Archived", 1_000)
        val deleted = budget("Deleted", 1_000)
        val last = budget("Last", 1_000)
        runBlocking {
            kit.budgets.archive(archived.meta.id)
            kit.budgets.delete(deleted.meta.id)
        }
        val ids = listOf(first, archived, "not an id!!", "0a0a0a0a-0000-4000-8000-000000000000", deleted, last)
        writeRaw(ids.joinToString(",") { if (it is Budget) it.meta.id.value else it.toString() })

        loadedViewModel()
            .state.value.budgetCards
            .map { it.budget.name } shouldBe listOf("First", "Last")
    }

    @Test
    fun `the whole state comes from one read in one transaction, with budgets pinned or not`() {
        runBlocking { world.start() }
        val counting = CountingRunner(services.runner)
        val groceries = budget("Groceries", 8_000)
        pin(groceries)

        val vm =
            HomeViewModel(
                services.identity,
                HomeReads(
                    services.transactionQueries,
                    services.budgetProgress,
                    services.settings,
                    services.recurringOverview,
                    services.recurringCatchUp,
                ),
                { NameLookups.read(services.accounts, services.categories, services.tags) },
                counting,
                TransactionUndo(services.transactions),
                clock,
            )
        awaitMain { vm.state.value.loaded }

        counting.calls shouldBe 1
        vm.state.value.budgetCards.size shouldBe 1
        vm.state.value.recent shouldBe emptyList()
    }

    /** Counts how often something asks for a transaction, so "one read" is a number. */
    private class CountingRunner(
        private val real: TransactionRunner,
    ) : TransactionRunner {
        var calls = 0
            private set

        override suspend fun <T> inTransaction(block: suspend () -> T): T {
            calls++
            return real.inTransaction(block)
        }
    }
}
