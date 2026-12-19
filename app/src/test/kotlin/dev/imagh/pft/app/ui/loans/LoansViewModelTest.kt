package dev.imagh.pft.app.ui.loans

import dev.imagh.pft.app.data.QueryWorld
import dev.imagh.pft.app.data.QueryWorld.Companion.ist
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.app.testing.awaitSettled
import dev.imagh.pft.app.testing.closeWhenIdle
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.loan.Loan
import dev.imagh.pft.ledger.loan.LoanDraft
import dev.imagh.pft.ledger.loan.LoanOverview
import dev.imagh.pft.ledger.loan.LoanRepository
import dev.imagh.pft.ledger.loan.LoanSummary
import dev.imagh.pft.money.Paise
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/**
 * [LoansViewModel] over real in-memory Room through the production wiring ([RoomTestKit], slice F6a, plan FD13):
 * what the screen reads and when (once on creation, the first resume skipped, again on a later resume or a reload),
 * and what it holds: the open and the closed loans with their progress, in core's order. The ViewModel runs on the
 * main dispatcher, so tests wait with [awaitMain]. Today is 8 Dec 2026.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LoansViewModelTest {
    private val database = TestDatabase.create()
    private val kit = RoomTestKit(database)
    private val world = QueryWorld(kit)
    private val today = LocalDate.of(2026, 12, 8)
    private val reads = CountingLoans(kit.loanRepository)
    private val overview = LoanOverview(kit.runner, reads, kit.transactionRepository)

    @Before
    fun start() {
        blocking { world.start() }
    }

    @After
    fun closeDatabase() = database.closeWhenIdle()

    private fun <T> blocking(block: suspend () -> T): T = runBlocking { block() }

    private fun viewModel() = LoansViewModel(overview, kit.loanSchedules).also { awaitMain { it.state.value.loaded } }

    /** Counts how often the lists are read: every read of the lists starts with `allLive`. */
    private class CountingLoans(
        private val real: LoanRepository,
    ) : LoanRepository by real {
        var reads = 0
            private set

        override suspend fun allLive(): List<Loan> {
            reads++
            return real.allLive()
        }
    }

    private fun loan(
        name: String,
        tenure: Int? = 240,
        before: Int = 0,
        emiRupees: Long = 25_000,
    ): Loan =
        blocking {
            kit.loans.create(
                LoanDraft(
                    lender = "HDFC Bank",
                    name = name,
                    emiAmount = Paise(emiRupees * 100),
                    firstEmiDate = LocalDate.of(2026, 1, 5),
                    tenureMonths = tenure,
                    emisBeforeTracking = before,
                ),
            )
        }

    /** An EMI of [loan]: a live expense linked to it, so progress counts it. */
    private fun emi(
        loan: Loan,
        day: Int,
    ) = blocking {
        val saved = world.spend(ist(2026, 11, day), world.item(2_500_000))
        kit.loanLinks.linkEmi(saved.transaction.meta.id, loan.meta.id)
    }

    private fun names(summaries: List<LoanSummary>) = summaries.map { it.loan.displayName }

    // --- reading

    @Test
    fun `it is loaded and empty with no loans`() {
        val vm = viewModel()

        vm.state.value.loaded shouldBe true
        vm.state.value.lists.open
            .shouldBeEmpty()
        vm.state.value.lists.closed
            .shouldBeEmpty()
    }

    @Test
    fun `it reads the open and the closed loans with their progress, once`() {
        val home = loan("Home loan", before = 36)
        emi(home, 5)
        emi(home, 6)
        val phone = loan("Phone EMI", tenure = null)
        emi(phone, 7)
        val old = loan("Laptop", tenure = 12)
        blocking { kit.loanSchedules.close(old.meta.id, today) }

        val vm = viewModel()

        val lists = vm.state.value.lists
        names(lists.open) shouldBe listOf("Home loan", "Phone EMI")
        names(lists.closed) shouldBe listOf("Laptop")
        lists.open[0].progress.paidCount shouldBe 38
        lists.open[1].progress.paidCount shouldBe 1
        lists.open[1].progress.progressBps shouldBe null
        lists.closed[0].loan.isClosed shouldBe true
        reads.reads shouldBe 1
    }

    @Test
    fun `an all paid loan stays among the open ones until it is closed`() {
        val done = loan("iPhone EMI", tenure = 2, before = 1)
        emi(done, 5)

        val vm = viewModel()

        val row =
            vm.state.value.lists.open
                .single()
        row.loan.meta.id shouldBe done.meta.id
        row.progress.allPaid shouldBe true
        vm.state.value.lists.closed
            .shouldBeEmpty()
    }

    @Test
    fun `each section is ordered by name ignoring case, then id, with a lender standing in for no name`() {
        loan("zulu")
        loan("Bike")
        blocking {
            kit.loans.create(
                LoanDraft(
                    lender = "axis Bank",
                    emiAmount = Paise(100_000),
                    firstEmiDate = LocalDate.of(2026, 1, 5),
                ),
            )
        }

        val vm = viewModel()

        names(vm.state.value.lists.open) shouldBe listOf("axis Bank", "Bike", "zulu")
    }

    @Test
    fun `a deleted loan is on neither list`() {
        val gone = loan("Old")
        loan("Kept")
        blocking { kit.loanSchedules.delete(gone.meta.id) }

        val vm = viewModel()

        names(vm.state.value.lists.open) shouldBe listOf("Kept")
        vm.state.value.lists.closed
            .shouldBeEmpty()
    }

    @Test
    fun `the first resume after creation reads nothing, the second reads once`() {
        val vm = viewModel()
        reads.reads shouldBe 1

        vm.onResume()
        database.awaitSettled()
        reads.reads shouldBe 1

        vm.onResume()
        awaitMain { reads.reads == 2 }
        database.awaitSettled()
        reads.reads shouldBe 2
    }

    @Test
    fun `a reload shows a loan added or closed meanwhile`() {
        val vm = viewModel()
        vm.state.value.lists.open
            .shouldBeEmpty()
        val added = loan("Car loan")

        vm.reload()
        awaitMain {
            vm.state.value.lists.open
                .isNotEmpty()
        }
        names(vm.state.value.lists.open) shouldBe listOf("Car loan")

        blocking { kit.loanSchedules.close(added.meta.id, today) }
        vm.reload()
        awaitMain {
            vm.state.value.lists.closed
                .isNotEmpty()
        }

        vm.state.value.lists.open
            .shouldBeEmpty()
        vm.state.value.lists.closed
            .single()
            .loan.meta.id shouldBe LoanId(added.meta.id.value)
    }
}
