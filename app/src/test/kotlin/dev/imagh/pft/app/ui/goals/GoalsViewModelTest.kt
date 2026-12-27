package dev.imagh.pft.app.ui.goals

import dev.imagh.pft.app.data.QueryWorld
import dev.imagh.pft.app.data.QueryWorld.Companion.ist
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.app.testing.awaitSettled
import dev.imagh.pft.app.testing.closeWhenIdle
import dev.imagh.pft.ledger.goal.Goal
import dev.imagh.pft.ledger.goal.GoalDraft
import dev.imagh.pft.ledger.goal.GoalOverview
import dev.imagh.pft.ledger.goal.GoalRepository
import dev.imagh.pft.ledger.goal.GoalSummary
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
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * [GoalsViewModel] over real in-memory Room through the production wiring ([RoomTestKit], slice G5a): what the
 * screen reads and when (once on creation, the first resume skipped, again on a later resume or a reload), whose
 * "today" the progress is worked out for, and what it holds. The ViewModel runs on the main dispatcher, so tests
 * wait with [awaitMain].
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GoalsViewModelTest {
    private val database = TestDatabase.create()
    private val kit = RoomTestKit(database)
    private val world = QueryWorld(kit)
    private val reads = CountingGoals(kit.goalRepository)
    private val overview = GoalOverview(kit.runner, reads, kit.transactionRepository)

    /** What the injected clock says now; a test moves it between reads. */
    private var now = Instant.parse("2026-12-22T06:00:00Z")
    private var zone: ZoneId = ZoneOffset.UTC

    @Before
    fun start() {
        blocking { world.start() }
    }

    @After
    fun closeDatabase() = database.closeWhenIdle()

    private fun <T> blocking(block: suspend () -> T): T = runBlocking { block() }

    private fun viewModel() =
        GoalsViewModel(overview, kit.goals) { Clock.fixed(now, zone) }.also { awaitMain { it.state.value.loaded } }

    /** Counts how often the lists are read: every read of the lists starts with `allLive`. */
    private class CountingGoals(
        private val real: GoalRepository,
    ) : GoalRepository by real {
        var reads = 0
            private set

        override suspend fun allLive(): List<Goal> {
            reads++
            return real.allLive()
        }
    }

    private fun goal(
        name: String,
        by: LocalDate? = null,
        before: Long = 0,
    ): Goal =
        blocking {
            kit.goals.create(GoalDraft(name, Paise(10_000_000), by, savedBeforeTracking = Paise(before * 100)))
        }

    private fun names(summaries: List<GoalSummary>) = summaries.map { it.goal.name }

    @Test
    fun `it is loaded and empty with no goals`() {
        val vm = viewModel()

        vm.state.value.loaded shouldBe true
        vm.state.value.lists.active
            .shouldBeEmpty()
        vm.state.value.lists.archived
            .shouldBeEmpty()
    }

    @Test
    fun `it reads the active and archived goals with their progress, in core's order, once`() {
        val fund = goal("zulu fund", before = 40_000)
        val contribution = blocking { world.spend(ist(2026, 11, 5), world.item(1_000_000)) }
        blocking { kit.goalLinks.link(contribution.transaction.meta.id, fund.meta.id) }
        goal("Bike")
        val old = goal("Old trip")
        blocking { kit.goals.archive(old.meta.id) }

        val vm = viewModel()

        val lists = vm.state.value.lists
        names(lists.active) shouldBe listOf("Bike", "zulu fund")
        names(lists.archived) shouldBe listOf("Old trip")
        lists.active[1].progress.saved shouldBe Paise(5_000_000)
        reads.reads shouldBe 1
    }

    @Test
    fun `progress is worked out for the day of the injected clock in its zone, asked again on each read`() {
        goal("Fund", by = LocalDate.of(2027, 3, 31))
        now = Instant.parse("2026-12-31T23:00:00Z")

        val vm = viewModel()

        fun monthsLeft() =
            vm.state.value.lists.active
                .single()
                .progress.monthsLeft
        monthsLeft() shouldBe 4

        zone = ZoneOffset.ofHours(2)
        vm.reload()

        awaitMain { monthsLeft() == 3 }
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
    fun `a reload shows a goal added meanwhile`() {
        val vm = viewModel()
        goal("Car")

        vm.reload()

        awaitMain {
            vm.state.value.lists.active
                .isNotEmpty()
        }
        names(vm.state.value.lists.active) shouldBe listOf("Car")
    }
}
