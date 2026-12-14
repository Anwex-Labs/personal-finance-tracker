package dev.imagh.pft.app.data.recurring

import android.database.sqlite.SQLiteConstraintException
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.runSuspending
import dev.imagh.pft.ledger.ids.OccurrenceId
import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.recurring.Occurrence
import dev.imagh.pft.recurring.OccurrenceState
import io.kotest.assertions.throwables.shouldThrow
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
 * [RoomOccurrenceRepository] through the real stack: the three states round-trip, `forRule` returns one rule's
 * occurrences only, a second row for the same rule and date is refused by the **unique index** (the guard that
 * keeps two concurrent catch-ups from writing a date twice, slice E plan ED5, §4), and a CREATED occurrence needs
 * a real transaction (foreign key). Occurrence ids are chosen by the test, as the real ones are deterministic.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RoomOccurrenceRepositoryTest {
    private val database = TestDatabase.create()
    private val kit = RoomTestKit(database)
    private val fixtures = RecurringTestFixtures(kit)
    private val repo = fixtures.occurrenceRepository

    @After
    fun closeDatabase() = database.close()

    private fun day(d: Int) = LocalDate.of(2026, 12, d)

    private suspend fun occurrence(
        id: String,
        rule: RecurringRuleId,
        due: LocalDate,
        state: OccurrenceState = OccurrenceState.PENDING,
        transaction: TransactionId? = null,
    ): Occurrence =
        kit.writer.create(repo, OccurrenceId(id)) { meta -> Occurrence(meta, rule, due, state, transaction) }

    @Test
    fun `a pending, a skipped and a created occurrence each round-trip`() =
        runSuspending {
            kit.initialise()
            val bank = fixtures.account("HDFC")
            val rule = fixtures.insertRule("rule-1", bank.meta.id).meta.id
            val txn = fixtures.transaction(bank.meta.id).meta.id

            val pending = occurrence("o1", rule, day(1))
            val skipped = occurrence("o2", rule, day(2), OccurrenceState.SKIPPED)
            val created = occurrence("o3", rule, day(3), OccurrenceState.CREATED, txn)

            repo.get(pending.meta.id) shouldBe pending
            repo.get(skipped.meta.id) shouldBe skipped
            repo.getLive(created.meta.id) shouldBe created
            repo.get(created.meta.id)!!.transactionId shouldBe txn
            repo.get(OccurrenceId("missing")) shouldBe null
        }

    @Test
    fun `forRule returns every occurrence of that rule and none of another`() =
        runSuspending {
            kit.initialise()
            val bank = fixtures.account("HDFC")
            val ruleA = fixtures.insertRule("rule-a", bank.meta.id).meta.id
            val ruleB = fixtures.insertRule("rule-b", bank.meta.id).meta.id
            val a1 = occurrence("o1", ruleA, day(1))
            val b1 = occurrence("o2", ruleB, day(1))
            val a2 = occurrence("o3", ruleA, day(8), OccurrenceState.SKIPPED)

            repo.forRule(ruleA).toSet() shouldBe setOf(a1, a2)
            repo.forRule(ruleB) shouldBe listOf(b1)
            repo.forRule(RecurringRuleId("none")) shouldBe emptyList()
        }

    @Test
    fun `forRule still returns a tombstoned occurrence, which still holds its date`() =
        runSuspending {
            kit.initialise()
            val bank = fixtures.account("HDFC")
            val rule = fixtures.insertRule("rule-1", bank.meta.id).meta.id
            val o1 = occurrence("o1", rule, day(1))
            kit.writer.delete(repo, o1.meta.id)

            repo.forRule(rule).map { it.meta.id } shouldBe listOf(o1.meta.id)
        }

    @Test
    fun `a second occurrence for the same rule and date is refused whatever its id, leaving one row`() =
        runSuspending {
            kit.initialise()
            val bank = fixtures.account("HDFC")
            val rule = fixtures.insertRule("rule-1", bank.meta.id).meta.id
            val first = occurrence("o1", rule, day(1))

            shouldThrow<SQLiteConstraintException> { occurrence("o2", rule, day(1), OccurrenceState.SKIPPED) }

            repo.forRule(rule) shouldBe listOf(first)
            fixtures.count("recurring_occurrence") shouldBe 1
            kit.trailOf("recurring_occurrence", "o2") shouldBe emptyList()
        }

    @Test
    fun `the same date on another rule, and another date on the same rule, are fine`() =
        runSuspending {
            kit.initialise()
            val bank = fixtures.account("HDFC")
            val ruleA = fixtures.insertRule("rule-a", bank.meta.id).meta.id
            val ruleB = fixtures.insertRule("rule-b", bank.meta.id).meta.id

            occurrence("o1", ruleA, day(1))
            occurrence("o2", ruleB, day(1))
            occurrence("o3", ruleA, day(2))

            fixtures.count("recurring_occurrence") shouldBe 3
        }

    @Test
    fun `an update that moves an occurrence onto another's date is refused and changes nothing`() =
        runSuspending {
            kit.initialise()
            val bank = fixtures.account("HDFC")
            val rule = fixtures.insertRule("rule-1", bank.meta.id).meta.id
            occurrence("o1", rule, day(1))
            val second = occurrence("o2", rule, day(2))

            shouldThrow<SQLiteConstraintException> {
                kit.writer.update(
                    repo,
                    second.meta.id,
                ) { it.copy(dueDate = day(1)) }
            }

            repo.get(second.meta.id) shouldBe second
        }

    @Test
    fun `a pending occurrence becomes created through an update`() =
        runSuspending {
            kit.initialise()
            val bank = fixtures.account("HDFC")
            val rule = fixtures.insertRule("rule-1", bank.meta.id).meta.id
            val txn = fixtures.transaction(bank.meta.id).meta.id
            val pending = occurrence("o1", rule, day(1))

            val created =
                kit.writer.update(
                    repo,
                    pending.meta.id,
                ) { it.copy(state = OccurrenceState.CREATED, transactionId = txn) }

            repo.get(pending.meta.id) shouldBe created
            repo.get(pending.meta.id)!!.state shouldBe OccurrenceState.CREATED
        }

    @Test
    fun `an occurrence for an unknown rule or an unknown transaction is refused by the foreign keys`() =
        runSuspending {
            kit.initialise()
            val bank = fixtures.account("HDFC")
            val rule = fixtures.insertRule("rule-1", bank.meta.id).meta.id

            shouldThrow<SQLiteConstraintException> { occurrence("o1", RecurringRuleId("ghost"), day(1)) }
            shouldThrow<SQLiteConstraintException> {
                occurrence("o2", rule, day(1), OccurrenceState.CREATED, TransactionId("ghost"))
            }

            fixtures.count("recurring_occurrence") shouldBe 0
        }

    @Test
    fun `a stored row the mapper refuses fails the read closed`() =
        runSuspending {
            kit.initialise()
            val bank = fixtures.account("HDFC")
            val rule = fixtures.insertRule("rule-1", bank.meta.id).meta.id
            val good = occurrence("o1", rule, day(1))
            database.openHelper.writableDatabase.execSQL(
                "UPDATE recurring_occurrence SET state = 'SECRET-7731' WHERE id = 'o1'",
            )

            val byId = shouldThrow<IllegalStateException> { repo.get(good.meta.id) }
            val byRule = shouldThrow<IllegalStateException> { repo.forRule(rule) }

            listOf(byId, byRule).forEach { failure ->
                failure.message.orEmpty() shouldContain "column state"
                failure.message.orEmpty() shouldNotContain "SECRET-7731"
            }
        }
}
