package dev.imagh.pft.app.data.goal

import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.runSuspending
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.goal.GoalDraft
import dev.imagh.pft.ledger.validation.LedgerLimits
import dev.imagh.pft.money.Paise
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/**
 * [RoomGoalRepository] and [GoalMapper] through the real stack: a goal round-trips with and without a target
 * date and when archived, `allLive` leaves out a tombstone, a write is audited, and a stored row the mapper
 * refuses fails every read path closed. Room cannot declare a `CHECK`, so the mapper is the schema's only guard
 * (slice G plan §4): each refusal here is its own case, names the **column** and never the stored value
 * (CLAUDE.md §3.7; the values are recognisable so a leak would show). No test relies on the order Room returns
 * rows in.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RoomGoalRepositoryTest {
    private val database = TestDatabase.create()
    private val kit = RoomTestKit(database)
    private val repo = kit.goalRepository

    @After
    fun closeDatabase() = database.close()

    private val dated =
        GoalDraft(
            name = "Emergency fund",
            targetAmount = Paise(10_000_000),
            targetDate = LocalDate.of(2027, 3, 31),
            savedBeforeTracking = Paise(4_000_000),
        )

    private val undated = GoalDraft(name = "New phone", targetAmount = Paise(8_000_000))

    /** A stored, valid goal as its row, ready to be corrupted one column at a time. */
    private suspend fun storedRow(): GoalEntity {
        kit.initialise()
        return GoalMapper.toRow(kit.goals.create(dated))
    }

    private fun failure(row: GoalEntity): String =
        shouldThrow<IllegalStateException> { GoalMapper.toModel(row) }.message.orEmpty()

    // Round trips ---------------------------------------------------------------------------------

    @Test
    fun `a goal with a target date round-trips and is audited as a create`() =
        runSuspending {
            kit.initialise()

            val created = kit.goals.create(dated)

            repo.get(created.meta.id) shouldBe created
            repo.getLive(created.meta.id) shouldBe created
            created.targetDate shouldBe LocalDate.of(2027, 3, 31)
            created.savedBeforeTracking shouldBe Paise(4_000_000)
            kit.trailOf("goal", created.meta.id.value).map { it.action } shouldBe listOf(AuditAction.CREATE)
        }

    @Test
    fun `a goal with no target date and nothing saved before round-trips`() =
        runSuspending {
            kit.initialise()

            val created = kit.goals.create(undated)

            val stored = repo.get(created.meta.id)
            stored shouldBe created
            stored?.targetDate shouldBe null
            stored?.savedBeforeTracking shouldBe Paise(0)
        }

    @Test
    fun `the columns of a stored goal are the model's values`() =
        runSuspending {
            val row = storedRow()

            row.name shouldBe "Emergency fund"
            row.targetAmount shouldBe 10_000_000L
            row.targetDate shouldBe "2027-03-31"
            row.savedBeforeTracking shouldBe 4_000_000L
            database.goalDao().byId(row.meta.id) shouldBe row
        }

    @Test
    fun `allLive keeps an archived goal and leaves a deleted one out`() =
        runSuspending {
            kit.initialise()
            val active = kit.goals.create(dated)
            val archived =
                kit.goals.archive(
                    kit.goals
                        .create(undated)
                        .meta.id,
                )
            val deleted = kit.goals.create(GoalDraft(name = "Old trip", targetAmount = Paise(100)))
            kit.goals.delete(deleted.meta.id)

            repo.allLive() shouldContainExactlyInAnyOrder listOf(active, archived)
            repo.get(archived.meta.id)?.meta?.isArchived shouldBe true
            repo.getLive(deleted.meta.id) shouldBe null
            repo.get(deleted.meta.id)?.meta?.isDeleted shouldBe true
        }

    // Fail closed ---------------------------------------------------------------------------------

    @Test
    fun `a target of zero, less or over the largest amount fails closed naming the column, not the value`() =
        runSuspending {
            val row = storedRow()

            listOf(0L, -4_242_424L, LedgerLimits.MAX_AMOUNT.value + 4_242_424L).forEach {
                val message = failure(row.copy(targetAmount = it))

                message shouldContain "column target_amount"
                message shouldNotContain "4242424"
            }
        }

    @Test
    fun `a saved-before amount below zero or over the largest amount fails closed naming the column`() =
        runSuspending {
            val row = storedRow()

            listOf(-1L, -4_242_424L, LedgerLimits.MAX_AMOUNT.value + 4_242_424L).forEach {
                val message = failure(row.copy(savedBeforeTracking = it))

                message shouldContain "column saved_before_tracking"
                message shouldNotContain "4242424"
            }
        }

    @Test
    fun `an unparsable target date fails closed naming the column, not the value`() =
        runSuspending {
            val row = storedRow()

            listOf("31-03-2027-SECRET", "", "2027-02-30").forEach {
                val message = failure(row.copy(targetDate = it))

                message shouldContain "column target_date"
                message shouldNotContain "SECRET"
                message shouldNotContain "2027"
            }
        }

    @Test
    fun `the smallest and largest amounts the rules allow are read`() =
        runSuspending {
            val row = storedRow()

            val smallest = GoalMapper.toModel(row.copy(targetAmount = 1, savedBeforeTracking = 0))
            val largest =
                GoalMapper.toModel(
                    row.copy(
                        targetAmount = LedgerLimits.MAX_AMOUNT.value,
                        savedBeforeTracking = LedgerLimits.MAX_AMOUNT.value,
                    ),
                )

            smallest.targetAmount shouldBe Paise(1)
            smallest.savedBeforeTracking shouldBe Paise(0)
            largest.targetAmount shouldBe LedgerLimits.MAX_AMOUNT
            largest.savedBeforeTracking shouldBe LedgerLimits.MAX_AMOUNT
        }

    @Test
    fun `a corrupt stored row fails every read path closed`() =
        runSuspending {
            val row = storedRow()
            database.goalDao().update(row.copy(targetAmount = 0))
            val id = GoalMapper.toModel(row).meta.id

            val reads: List<suspend () -> Any?> = listOf({ repo.get(id) }, { repo.getLive(id) }, { repo.allLive() })

            reads.forEach { read ->
                shouldThrow<IllegalStateException> { read() }.message.orEmpty() shouldContain "column target_amount"
            }
        }
}
