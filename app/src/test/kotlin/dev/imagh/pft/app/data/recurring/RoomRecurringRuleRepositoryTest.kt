package dev.imagh.pft.app.data.recurring

import android.database.sqlite.SQLiteConstraintException
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.runSuspending
import dev.imagh.pft.ledger.audit.FieldChange
import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.ledger.ids.TagId
import dev.imagh.pft.ledger.loan.LoanDraft
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.RecurringRule
import dev.imagh.pft.recurring.RuleKind
import dev.imagh.pft.recurring.RuleStatus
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
 * [RoomRecurringRuleRepository] through the real stack: a rule and its tag rows round-trip, and a write puts the
 * `recurring_rule` row and its `recurring_rule_tag` rows in **one** Room transaction, so a bad tag leaves
 * neither a rule nor a partial tag set behind and no audit entry (slice E plan §4, digest "all or nothing"). A
 * stored row that the mapper refuses is refused on every read path. The repository is driven directly, outside any
 * service transaction, to prove it nests its own. No test relies on the order Room returns rows in.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RoomRecurringRuleRepositoryTest {
    private val database = TestDatabase.create()
    private val kit = RoomTestKit(database)
    private val fixtures = RecurringTestFixtures(kit)
    private val repo = fixtures.ruleRepository

    private val loanDraft =
        LoanDraft("HDFC Bank", emiAmount = Paise(450_000), firstEmiDate = LocalDate.of(2026, 12, 5))

    @After
    fun closeDatabase() = database.close()

    @Test
    fun `a rule with tags round-trips with its tag rows`() =
        runSuspending {
            kit.initialise()
            val bank = fixtures.account("HDFC")
            val food = fixtures.category("Food")
            val work = fixtures.tag("Work")
            val trip = fixtures.tag("Trip")

            val stored =
                fixtures.insertRule(
                    "rule-1",
                    bank.meta.id,
                    food.meta.id,
                    setOf(work.meta.id, trip.meta.id),
                )

            repo.get(stored.meta.id) shouldBe stored
            repo.getLive(stored.meta.id) shouldBe stored
            repo.get(stored.meta.id)!!.tagIds shouldBe setOf(work.meta.id, trip.meta.id)
            fixtures.count("recurring_rule") shouldBe 1
            fixtures.count("recurring_rule_tag") shouldBe 2
        }

    @Test
    fun `a transfer rule with a destination and a paused status round-trips`() =
        runSuspending {
            kit.initialise()
            val bank = fixtures.account("HDFC")
            val savings = fixtures.account("Savings")

            val stored =
                fixtures.insertRule("rule-1", bank.meta.id) {
                    it.copy(
                        type = TransactionType.TRANSFER,
                        toAccountId = savings.meta.id,
                        endDate = LocalDate.of(2027, 11, 30),
                        status = RuleStatus.PAUSED,
                        statusSince = LocalDate.of(2026, 12, 5),
                    )
                }

            repo.get(stored.meta.id) shouldBe stored
        }

    @Test
    fun `an unknown id reads as nothing`() =
        runSuspending {
            kit.initialise()

            repo.get(RecurringRuleId("missing")) shouldBe null
            repo.getLive(RecurringRuleId("missing")) shouldBe null
        }

    @Test
    fun `allLive gives each rule its own tags and leaves out a tombstone`() =
        runSuspending {
            kit.initialise()
            val bank = fixtures.account("HDFC")
            val work = fixtures.tag("Work")
            val trip = fixtures.tag("Trip")
            val a = fixtures.insertRule("rule-a", bank.meta.id, tags = setOf(work.meta.id))
            val b = fixtures.insertRule("rule-b", bank.meta.id, tags = setOf(trip.meta.id, work.meta.id))
            val c = fixtures.insertRule("rule-c", bank.meta.id)
            val gone = fixtures.insertRule("rule-gone", bank.meta.id, tags = setOf(trip.meta.id))
            kit.writer.delete(repo, gone.meta.id)

            repo.allLive().toSet() shouldBe setOf(a, b, c)
            // The tombstone is still readable by id, and not live.
            repo.get(gone.meta.id)!!.meta.isDeleted shouldBe true
            repo.getLive(gone.meta.id) shouldBe null
        }

    @Test
    fun `allLive with no rules is empty`() =
        runSuspending {
            kit.initialise()

            repo.allLive() shouldBe emptyList()
        }

    @Test
    fun `an update replaces the tag rows as a set`() =
        runSuspending {
            kit.initialise()
            val bank = fixtures.account("HDFC")
            val work = fixtures.tag("Work")
            val trip = fixtures.tag("Trip")
            val home = fixtures.tag("Home")
            val original = fixtures.insertRule("rule-1", bank.meta.id, tags = setOf(work.meta.id, trip.meta.id))
            val other = fixtures.insertRule("rule-2", bank.meta.id, tags = setOf(work.meta.id))

            val edited =
                kit.writer.update(
                    repo,
                    original.meta.id,
                ) { it.copy(tagIds = setOf(trip.meta.id, home.meta.id)) }

            repo.get(original.meta.id) shouldBe edited
            repo.get(original.meta.id)!!.tagIds shouldBe setOf(trip.meta.id, home.meta.id)
            // The other rule's tag rows are untouched.
            repo.get(other.meta.id)!!.tagIds shouldBe setOf(work.meta.id)
            fixtures.count("recurring_rule_tag") shouldBe 3
        }

    @Test
    fun `an update to no tags clears the tag rows`() =
        runSuspending {
            kit.initialise()
            val bank = fixtures.account("HDFC")
            val work = fixtures.tag("Work")
            val original = fixtures.insertRule("rule-1", bank.meta.id, tags = setOf(work.meta.id))

            kit.writer.update(repo, original.meta.id) { it.copy(tagIds = emptySet()) }

            repo.get(original.meta.id)!!.tagIds shouldBe emptySet()
            fixtures.count("recurring_rule_tag") shouldBe 0
        }

    @Test
    fun `an insert with an unknown tag leaves no rule, no tag rows and no audit entry`() =
        runSuspending {
            kit.initialise()
            val bank = fixtures.account("HDFC")
            val work = fixtures.tag("Work")

            // The rule row is written first and the tag rows second; the ghost tag fails the second write.
            shouldThrow<SQLiteConstraintException> {
                fixtures.insertRule("rule-1", bank.meta.id, tags = setOf(work.meta.id, TagId("ghost-tag")))
            }

            fixtures.count("recurring_rule") shouldBe 0
            fixtures.count("recurring_rule_tag") shouldBe 0
            kit.trailOf("recurring_rule", "rule-1") shouldBe emptyList()
        }

    @Test
    fun `a repository insert outside any service transaction is still all or nothing`() =
        runSuspending {
            kit.initialise()
            val bank = fixtures.account("HDFC")
            val work = fixtures.tag("Work")
            val meta = kit.writer.create(repo, RecurringRuleId("seed")) { fixtures.rule(it, bank.meta.id) }.meta

            val ghost =
                fixtures.rule(
                    meta.copy(id = RecurringRuleId("rule-2")),
                    bank.meta.id,
                    tags = setOf(work.meta.id, TagId("ghost")),
                )
            shouldThrow<SQLiteConstraintException> { repo.insert(ghost) }

            repo.get(RecurringRuleId("rule-2")) shouldBe null
            fixtures.count("recurring_rule") shouldBe 1
            fixtures.count("recurring_rule_tag") shouldBe 0
        }

    @Test
    fun `a repository update outside any service transaction is still all or nothing`() =
        runSuspending {
            kit.initialise()
            val bank = fixtures.account("HDFC")
            val work = fixtures.tag("Work")
            val original = fixtures.insertRule("rule-1", bank.meta.id, tags = setOf(work.meta.id))

            shouldThrow<SQLiteConstraintException> {
                repo.update(original.copy(name = "Changed", tagIds = setOf(TagId("ghost"))))
            }

            repo.get(original.meta.id) shouldBe original
            fixtures.count("recurring_rule_tag") shouldBe 1
        }

    @Test
    fun `an update with an unknown tag leaves the rule row, its old tags and its audit trail unchanged`() =
        runSuspending {
            kit.initialise()
            val bank = fixtures.account("HDFC")
            val work = fixtures.tag("Work")
            val original = fixtures.insertRule("rule-1", bank.meta.id, tags = setOf(work.meta.id))
            val trailBefore = kit.trailOf("recurring_rule", "rule-1")

            // The update writes the rule row first, then replaces the tag rows: the ghost fails the second step.
            shouldThrow<SQLiteConstraintException> {
                kit.writer.update(repo, original.meta.id) { it.copy(name = "Changed", tagIds = setOf(TagId("ghost"))) }
            }

            repo.get(original.meta.id) shouldBe original
            fixtures.count("recurring_rule_tag") shouldBe 1
            kit.trailOf("recurring_rule", "rule-1") shouldBe trailBefore
        }

    @Test
    fun `an update of a rule that is not stored fails naming the kind and not the id`() =
        runSuspending {
            kit.initialise()
            val bank = fixtures.account("HDFC")
            val meta = kit.writer.create(repo, RecurringRuleId("seed")) { fixtures.rule(it, bank.meta.id) }.meta

            val message =
                shouldThrow<IllegalStateException> {
                    repo.update(fixtures.rule(meta.copy(id = RecurringRuleId("ghost-rule-id")), bank.meta.id))
                }.message.orEmpty()

            message shouldContain "recurring_rule"
            message shouldNotContain "ghost-rule-id"
        }

    @Test
    fun `a rule that references a missing account or category is refused by the foreign keys`() =
        runSuspending {
            kit.initialise()
            val bank = fixtures.account("HDFC")

            shouldThrow<SQLiteConstraintException> { fixtures.insertRule("rule-1", AccountId("ghost")) }
            shouldThrow<SQLiteConstraintException> {
                fixtures.insertRule("rule-2", bank.meta.id, category = CategoryId("ghost"))
            }

            fixtures.count("recurring_rule") shouldBe 0
        }

    @Test
    fun `an EMI rule with its loan id round-trips`() =
        runSuspending {
            kit.initialise()
            val bank = fixtures.account("HDFC")
            val loan = kit.loans.create(loanDraft)

            val stored =
                fixtures.insertRule("rule-1", bank.meta.id) {
                    it.copy(kind = RuleKind.EMI, loanId = loan.meta.id)
                }

            repo.get(stored.meta.id) shouldBe stored
            repo.get(stored.meta.id)!!.loanId shouldBe loan.meta.id
            repo.allLive() shouldBe listOf(stored)
        }

    @Test
    fun `an anchored EMI rule round-trips its anchor day through Room and is audited as anchor_day`() =
        runSuspending {
            kit.initialise()
            val bank = fixtures.account("HDFC")
            val loan = kit.loans.create(loanDraft)

            val stored =
                fixtures.insertRule("rule-1", bank.meta.id) {
                    it.copy(
                        kind = RuleKind.EMI,
                        loanId = loan.meta.id,
                        startDate = LocalDate.of(2026, 2, 28),
                        anchorDay = 31,
                    )
                }

            repo.get(stored.meta.id) shouldBe stored
            repo.get(stored.meta.id)!!.anchorDay shouldBe 31
            repo.allLive() shouldBe listOf(stored)
            repo.rulesOfLoan(loan.meta.id) shouldBe listOf(stored)
            database.openHelper.writableDatabase
                .query("SELECT anchor_day FROM recurring_rule WHERE id = 'rule-1'")
                .use {
                    it.moveToFirst() shouldBe true
                    it.getInt(0) shouldBe 31
                }
            kit.trailOf("recurring_rule", "rule-1").single().changes["anchor_day"] shouldBe FieldChange(null, "31")
        }

    @Test
    fun `rulesOfLoan returns that loan's rules with deleted ones, and no other loan's or plain rule`() =
        runSuspending {
            kit.initialise()
            val bank = fixtures.account("HDFC")
            val food = fixtures.category("Food")
            val work = fixtures.tag("Work")
            val loan = kit.loans.create(loanDraft)
            val other = kit.loans.create(loanDraft.copy(lender = "SBI"))

            fun emi(owner: LoanId) = { rule: RecurringRule -> rule.copy(kind = RuleKind.EMI, loanId = owner) }
            val live = fixtures.insertRule("rule-1", bank.meta.id, food.meta.id, setOf(work.meta.id), emi(loan.meta.id))
            fixtures.insertRule("rule-2", bank.meta.id, build = emi(loan.meta.id))
            val tombstone = kit.writer.delete(repo, RecurringRuleId("rule-2"))
            fixtures.insertRule("rule-3", bank.meta.id, build = emi(other.meta.id))
            fixtures.insertRule("rule-4", bank.meta.id)

            val found = repo.rulesOfLoan(loan.meta.id)

            found.sortedBy { it.meta.id.value } shouldBe listOf(live, tombstone)
            found.first { it.meta.id == live.meta.id }.tagIds shouldBe setOf(work.meta.id)
            repo.rulesOfLoan(LoanId("ghost")) shouldBe emptyList()
        }

    @Test
    fun `an EMI rule that points at a missing loan is refused by the foreign key`() =
        runSuspending {
            kit.initialise()
            val bank = fixtures.account("HDFC")

            shouldThrow<SQLiteConstraintException> {
                fixtures.insertRule("rule-1", bank.meta.id) { it.copy(kind = RuleKind.EMI, loanId = LoanId("ghost")) }
            }

            fixtures.count("recurring_rule") shouldBe 0
            kit.trailOf("recurring_rule", "rule-1") shouldBe emptyList()
        }

    @Test
    fun `a stored EMI row without a loan id and a stored loan id on a plain rule fail every read path closed`() =
        runSuspending {
            kit.initialise()
            val bank = fixtures.account("HDFC")
            val loan = kit.loans.create(loanDraft)
            val emi = fixtures.insertRule("emi-1", bank.meta.id) { it.copy(kind = RuleKind.EMI, loanId = loan.meta.id) }
            val db = database.openHelper.writableDatabase

            // kind = EMI with no loan_id.
            db.execSQL("UPDATE recurring_rule SET loan_id = NULL WHERE id = 'emi-1'")
            val missing = shouldThrow<IllegalStateException> { repo.get(emi.meta.id) }
            val missingAll = shouldThrow<IllegalStateException> { repo.allLive() }
            // loan_id set on a rule that is not an EMI.
            db.execSQL(
                "UPDATE recurring_rule SET kind = 'RECURRING', loan_id = ? WHERE id = 'emi-1'",
                arrayOf(loan.meta.id.value),
            )
            val extra = shouldThrow<IllegalStateException> { repo.getLive(emi.meta.id) }
            val extraAll = shouldThrow<IllegalStateException> { repo.allLive() }

            listOf(missing, missingAll, extra, extraAll).forEach { failure ->
                failure.message.orEmpty() shouldContain "column loan_id"
                failure.message.orEmpty() shouldNotContain loan.meta.id.value
            }
        }

    @Test
    fun `a stored row the mapper refuses fails every read path closed`() =
        runSuspending {
            kit.initialise()
            val bank = fixtures.account("HDFC")
            val good = fixtures.insertRule("rule-1", bank.meta.id)
            database.openHelper.writableDatabase.execSQL(
                "UPDATE recurring_rule SET frequency = 'SECRET-7731' WHERE id = 'rule-1'",
            )

            val byId = shouldThrow<IllegalStateException> { repo.get(good.meta.id) }
            val live = shouldThrow<IllegalStateException> { repo.getLive(good.meta.id) }
            val all = shouldThrow<IllegalStateException> { repo.allLive() }

            listOf(byId, live, all).forEach { failure ->
                failure.message.orEmpty() shouldContain "column frequency"
                failure.message.orEmpty() shouldNotContain "SECRET-7731"
            }
        }
}
