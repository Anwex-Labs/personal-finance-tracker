package dev.imagh.pft.app.data

import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.runSuspending
import dev.imagh.pft.budget.Budget
import dev.imagh.pft.budget.BudgetCounting
import dev.imagh.pft.budget.BudgetDraft
import dev.imagh.pft.budget.BudgetEdit
import dev.imagh.pft.budget.BudgetScope
import dev.imagh.pft.budget.period.BudgetSchedule
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.audit.AuditEntry
import dev.imagh.pft.ledger.audit.AuditSource
import dev.imagh.pft.ledger.goal.Goal
import dev.imagh.pft.ledger.goal.GoalDraft
import dev.imagh.pft.ledger.goal.GoalEdit
import dev.imagh.pft.ledger.ids.AuditEntryId
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.ids.GoalId
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.ledger.loan.Loan
import dev.imagh.pft.ledger.loan.LoanDraft
import dev.imagh.pft.ledger.loan.LoanEdit
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.RecurringRule
import dev.imagh.pft.recurring.RecurringRuleDraft
import dev.imagh.pft.recurring.RuleKind
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.schedule.Frequency
import dev.imagh.pft.recurring.schedule.RecurrenceSchedule
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

/**
 * `AuditQueries.forBudget` through the real stack (slice D D4e): a budget's own entries and those of all its limit
 * revisions, oldest first with a total order, and nothing from another budget or another kind of record; and
 * `AuditQueries.forRecurringRule` (slice E E4e): a rule's own entries and its occurrences', the same way; and
 * `AuditQueries.forLoan` (slice F F6d): a loan's own entries, the same way; and `AuditQueries.forGoal` (slice G
 * G5d): a goal's own entries, the same way.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RoomAuditQueriesTest {
    private val database = TestDatabase.create()
    private val kit = RoomTestKit(database)

    @After
    fun closeDatabase() = database.close()

    private val anchor = LocalDate.of(2026, 11, 1)

    private suspend fun create(name: String): Budget =
        kit.budgets.create(
            BudgetDraft(name, BudgetSchedule(PeriodType.MONTHLY, anchor), Paise(800_00), BudgetCounting.Auto()),
        )

    private suspend fun editLimit(
        budget: Budget,
        limit: Long,
        today: LocalDate,
    ) = kit.budgets.edit(budget.meta.id, BudgetEdit(budget.name, Paise(limit), BudgetScope(), 8_000), today)

    private suspend fun history(id: String) = kit.auditQueries.forBudget(BudgetId(id))

    /** Appends an empty UPDATE row for [type] and [entityId] with a chosen entry [id] and time [at]. */
    private suspend fun entry(
        id: String,
        type: String,
        entityId: String,
        at: Instant,
    ) {
        val me = kit.identity.requireIdentity()
        kit.auditLog.append(
            AuditEntry(
                AuditEntryId(id),
                type,
                entityId,
                AuditAction.UPDATE,
                emptyMap(),
                me.user.id,
                me.device.id,
                AuditSource.MANUAL,
                at,
            ),
        )
    }

    @Test
    fun `returns the budget's and its revisions' entries, oldest first, and nothing of another budget`() =
        runSuspending {
            kit.initialise()
            val food = create("Food")
            val other = create("Travel")
            kit.clock.advance(Duration.ofMinutes(1))
            // December is a later period: revision 2 is inserted (a CREATE of a second revision row).
            editLimit(food, 900_00, LocalDate.of(2026, 12, 15))
            // Another budget's edit lands between this budget's two edits, so store order and time order differ.
            kit.clock.advance(Duration.ofMinutes(1))
            editLimit(other, 700_00, LocalDate.of(2026, 12, 16))
            kit.clock.advance(Duration.ofMinutes(1))
            // The same period again: revision 2 is updated.
            editLimit(food, 950_00, LocalDate.of(2026, 12, 20))

            val trail = history(food.meta.id.value)

            trail.map { it.entityType to it.action } shouldContainExactlyInAnyOrder
                listOf(
                    "budget" to AuditAction.CREATE,
                    "budget_revision" to AuditAction.CREATE,
                    "budget_revision" to AuditAction.CREATE,
                    "budget_revision" to AuditAction.UPDATE,
                )
            trail.map { it.at } shouldContainExactly trail.map { it.at }.sorted()
            trail.last().let { it.entityType to it.action } shouldBe ("budget_revision" to AuditAction.UPDATE)
            // Every revision entry belongs to this budget: the other budget's revisions are not among them.
            val otherRevisions = kit.budgetRevisionRepository.forBudget(other.meta.id).map { it.meta.id.value }
            trail.none { it.entityId == other.meta.id.value || it.entityId in otherRevisions } shouldBe true
        }

    @Test
    fun `a time tie is broken by the entry id, whatever order the rows were stored in`() =
        runSuspending {
            kit.initialise()
            val food = create("Food")
            val revision =
                kit.budgetRevisionRepository
                    .forBudget(food.meta.id)
                    .single()
                    .meta.id.value
            val at = Instant.parse("2030-01-01T00:00:00Z")
            entry("zz-late-id", "budget", food.meta.id.value, at)
            entry("aa-early-id", "budget_revision", revision, at)
            entry("mm-older-time", "budget", food.meta.id.value, at.minusSeconds(1))

            history(food.meta.id.value).takeLast(3).map { it.id.value } shouldContainExactly
                listOf("mm-older-time", "aa-early-id", "zz-late-id")
        }

    @Test
    fun `a deleted budget keeps its history, its revisions' entries included`() =
        runSuspending {
            kit.initialise()
            val food = create("Food")
            kit.clock.advance(Duration.ofMinutes(1))
            kit.budgets.delete(food.meta.id)

            val trail = history(food.meta.id.value)

            trail.map { it.entityType to it.action } shouldContainExactlyInAnyOrder
                listOf(
                    "budget" to AuditAction.CREATE,
                    "budget_revision" to AuditAction.CREATE,
                    "budget" to AuditAction.DELETE,
                )
        }

    @Test
    fun `an entry about another kind of record that happens to share the id is not returned`() =
        runSuspending {
            kit.initialise()
            val food = create("Food")
            val revision =
                kit.budgetRevisionRepository
                    .forBudget(food.meta.id)
                    .single()
                    .meta.id.value
            val at = Instant.parse("2030-01-01T00:00:00Z")
            entry("x-category", "category", food.meta.id.value, at)
            entry("x-revision-as-budget", "budget_revision", food.meta.id.value, at)
            entry("x-budget-as-revision", "budget", revision, at)
            entry("x-category-as-revision", "category", revision, at)

            history(food.meta.id.value).map { it.id.value }.any { it.startsWith("x-") } shouldBe false
        }

    @Test
    fun `an unknown budget has an empty history`() =
        runSuspending {
            kit.initialise()
            create("Food")

            history("no-such-budget") shouldContainExactly emptyList()
        }

    private val today = LocalDate.of(2026, 12, 8)

    private suspend fun rule(
        world: QueryWorld,
        name: String,
    ): RecurringRule =
        kit.recurring.create(
            RecurringRuleDraft(
                name = name,
                kind = RuleKind.RECURRING,
                type = TransactionType.EXPENSE,
                amount = Paise(649_00),
                accountId = world.bank.meta.id,
                toAccountId = null,
                categoryId = world.groceries.meta.id,
                tagIds = emptySet(),
                schedule = RecurrenceSchedule(Frequency.MONTHLY, 1, LocalDate.of(2026, 10, 1), null, null),
                mode = RuleMode.CONFIRM,
            ),
            today,
        )

    private suspend fun recurringTrail(id: String) = kit.auditQueries.forRecurringRule(RecurringRuleId(id))

    @Test
    fun `forRecurringRule returns the rule's and its occurrences' entries in time order and none of another rule`() =
        runSuspending {
            val world = QueryWorld(kit).start()
            val rent = rule(world, "Rent")
            val other = rule(world, "Netflix")
            kit.clock.advance(Duration.ofMinutes(1))
            // Two of the rule's dates are handled, one of the other rule's lands between them.
            kit.recurringCatchUp.skip(rent.meta.id, LocalDate.of(2026, 10, 1), today)
            kit.clock.advance(Duration.ofMinutes(1))
            kit.recurringCatchUp.skip(other.meta.id, LocalDate.of(2026, 10, 1), today)
            kit.clock.advance(Duration.ofMinutes(1))
            kit.recurringCatchUp.skip(rent.meta.id, LocalDate.of(2026, 11, 1), today)
            kit.clock.advance(Duration.ofMinutes(1))
            kit.recurring.pause(rent.meta.id, today)

            val trail = recurringTrail(rent.meta.id.value)

            trail.map { it.entityType to it.action } shouldContainExactly
                listOf(
                    "recurring_rule" to AuditAction.CREATE,
                    "recurring_occurrence" to AuditAction.CREATE,
                    "recurring_occurrence" to AuditAction.CREATE,
                    "recurring_rule" to AuditAction.UPDATE,
                )
            trail.map { it.at } shouldContainExactly trail.map { it.at }.sorted()
            val otherOccurrences = kit.occurrenceRepository.forRule(other.meta.id).map { it.meta.id.value }
            trail.none { it.entityId == other.meta.id.value || it.entityId in otherOccurrences } shouldBe true
        }

    @Test
    fun `forRecurringRule keeps a deleted rule's history and breaks a time tie by the entry id`() =
        runSuspending {
            val world = QueryWorld(kit).start()
            val rent = rule(world, "Rent")
            kit.recurringCatchUp.skip(rent.meta.id, LocalDate.of(2026, 10, 1), today)
            val occurrence =
                kit.occurrenceRepository
                    .forRule(rent.meta.id)
                    .single()
                    .meta.id.value
            kit.recurring.delete(rent.meta.id)
            val at = Instant.parse("2030-01-01T00:00:00Z")
            entry("zz-late-id", "recurring_rule", rent.meta.id.value, at)
            entry("aa-early-id", "recurring_occurrence", occurrence, at)

            val trail = recurringTrail(rent.meta.id.value)

            trail.map { it.action }.contains(AuditAction.DELETE) shouldBe true
            trail.takeLast(2).map { it.id.value } shouldContainExactly listOf("aa-early-id", "zz-late-id")
        }

    @Test
    fun `forRecurringRule ignores another kind of record that shares an id, and an unknown rule is empty`() =
        runSuspending {
            val world = QueryWorld(kit).start()
            val rent = rule(world, "Rent")
            kit.recurringCatchUp.skip(rent.meta.id, LocalDate.of(2026, 10, 1), today)
            val occurrence =
                kit.occurrenceRepository
                    .forRule(rent.meta.id)
                    .single()
                    .meta.id.value
            val own = recurringTrail(rent.meta.id.value)
            own.map { it.entityType to it.action } shouldContainExactly
                listOf(
                    "recurring_rule" to AuditAction.CREATE,
                    "recurring_occurrence" to AuditAction.CREATE,
                )
            val at = Instant.parse("2030-01-01T00:00:00Z")
            entry("x-category", "category", rent.meta.id.value, at)
            entry("x-occurrence-as-rule", "recurring_occurrence", rent.meta.id.value, at)
            entry("x-rule-as-occurrence", "recurring_rule", occurrence, at)
            entry("x-category-as-occurrence", "category", occurrence, at)

            recurringTrail(rent.meta.id.value).map { it.id } shouldContainExactly own.map { it.id }
            recurringTrail("no-such-rule") shouldContainExactly emptyList()
        }

    private suspend fun loan(lender: String): Loan =
        kit.loans.create(
            LoanDraft(
                lender = lender,
                emiAmount = Paise(24_500_00),
                firstEmiDate = LocalDate.of(2026, 1, 5),
                tenureMonths = 240,
            ),
        )

    private suspend fun loanTrail(id: String) = kit.auditQueries.forLoan(LoanId(id))

    @Test
    fun `forLoan returns the loan's entries in time order and none of another loan`() =
        runSuspending {
            kit.initialise()
            val home = loan("HDFC")
            val other = loan("Axis")
            kit.clock.advance(Duration.ofMinutes(1))
            kit.loans.edit(home.meta.id, LoanEdit("HDFC", null, null, Paise(25_000_00), 240, null, null))
            kit.clock.advance(Duration.ofMinutes(1))
            // Another loan's change lands between this loan's edit and its close, so store order and time differ.
            kit.loans.close(other.meta.id, LocalDate.of(2026, 12, 1))
            kit.clock.advance(Duration.ofMinutes(1))
            kit.loans.close(home.meta.id, LocalDate.of(2026, 12, 2))
            kit.clock.advance(Duration.ofMinutes(1))
            kit.loans.reopen(home.meta.id)

            val trail = loanTrail(home.meta.id.value)

            trail.map { it.entityType to it.action } shouldContainExactly
                listOf(
                    "loan" to AuditAction.CREATE,
                    "loan" to AuditAction.UPDATE,
                    "loan" to AuditAction.UPDATE,
                    "loan" to AuditAction.UPDATE,
                )
            trail.map { it.at } shouldContainExactly trail.map { it.at }.sorted()
            trail.map { it.changes.keys } shouldContainExactly
                listOf(
                    trail.first().changes.keys,
                    setOf("emi_amount"),
                    setOf("closed_on"),
                    setOf("closed_on"),
                )
            trail.none { it.entityId == other.meta.id.value } shouldBe true
            loanTrail(other.meta.id.value).map { it.action } shouldContainExactly
                listOf(AuditAction.CREATE, AuditAction.UPDATE)
        }

    @Test
    fun `forLoan keeps a deleted loan's history and breaks a time tie by the entry id`() =
        runSuspending {
            kit.initialise()
            val home = loan("HDFC")
            kit.clock.advance(Duration.ofMinutes(1))
            kit.loans.delete(home.meta.id)
            kit.clock.advance(Duration.ofMinutes(1))
            kit.loans.restore(home.meta.id)
            kit.clock.advance(Duration.ofMinutes(1))
            kit.loans.delete(home.meta.id)
            val at = Instant.parse("2030-01-01T00:00:00Z")
            entry("zz-late-id", "loan", home.meta.id.value, at)
            entry("aa-early-id", "loan", home.meta.id.value, at)

            val trail = loanTrail(home.meta.id.value)

            trail.take(4).map { it.action } shouldContainExactly
                listOf(AuditAction.CREATE, AuditAction.DELETE, AuditAction.RESTORE, AuditAction.DELETE)
            trail.takeLast(2).map { it.id.value } shouldContainExactly listOf("aa-early-id", "zz-late-id")
        }

    @Test
    fun `forLoan ignores another kind of record that shares the id, and an unknown loan is empty`() =
        runSuspending {
            kit.initialise()
            val home = loan("HDFC")
            val own = loanTrail(home.meta.id.value)
            val at = Instant.parse("2030-01-01T00:00:00Z")
            entry("x-category", "category", home.meta.id.value, at)
            entry("x-budget", "budget", home.meta.id.value, at)
            entry("x-rule", "recurring_rule", home.meta.id.value, at)

            loanTrail(home.meta.id.value).map { it.id } shouldContainExactly own.map { it.id }
            own.map { it.action } shouldContainExactly listOf(AuditAction.CREATE)
            loanTrail("no-such-loan") shouldContainExactly emptyList()
        }

    private suspend fun goal(name: String): Goal = kit.goals.create(GoalDraft(name, Paise(1_00_000_00)))

    private suspend fun goalTrail(id: String) = kit.auditQueries.forGoal(GoalId(id))

    @Test
    fun `forGoal returns the goal's entries in time order and none of another goal`() =
        runSuspending {
            kit.initialise()
            val fund = goal("Emergency fund")
            val other = goal("Holiday")
            kit.clock.advance(Duration.ofMinutes(1))
            kit.goals.edit(fund.meta.id, GoalEdit("Emergency fund", Paise(1_50_000_00), null, Paise.ZERO))
            kit.clock.advance(Duration.ofMinutes(1))
            // Another goal's change lands between this goal's edit and its archive, so the goal's rows are not
            // contiguous in the store.
            kit.goals.archive(other.meta.id)
            kit.clock.advance(Duration.ofMinutes(1))
            kit.goals.archive(fund.meta.id)
            kit.clock.advance(Duration.ofMinutes(1))
            kit.goals.unarchive(fund.meta.id)

            val trail = goalTrail(fund.meta.id.value)

            trail.map { it.entityType to it.action } shouldContainExactly
                listOf(
                    "goal" to AuditAction.CREATE,
                    "goal" to AuditAction.UPDATE,
                    "goal" to AuditAction.ARCHIVE,
                    "goal" to AuditAction.UNARCHIVE,
                )
            trail.map { it.at } shouldContainExactly trail.map { it.at }.sorted()
            trail.map { it.entityId }.toSet() shouldBe setOf(fund.meta.id.value)
            goalTrail(other.meta.id.value).map { it.action } shouldContainExactly
                listOf(AuditAction.CREATE, AuditAction.ARCHIVE)
        }

    @Test
    fun `forGoal keeps a deleted goal's history and breaks a time tie by the entry id`() =
        runSuspending {
            kit.initialise()
            val fund = goal("Emergency fund")
            kit.clock.advance(Duration.ofMinutes(1))
            kit.goals.delete(fund.meta.id)

            goalTrail(fund.meta.id.value).map { it.action } shouldContainExactly
                listOf(AuditAction.CREATE, AuditAction.DELETE)

            val at = Instant.parse("2030-01-01T00:00:00Z")
            entry("zz-late-id", "goal", fund.meta.id.value, at)
            entry("aa-early-id", "goal", fund.meta.id.value, at)
            entry("mm-older-time", "goal", fund.meta.id.value, at.minusSeconds(1))

            goalTrail(fund.meta.id.value).takeLast(3).map { it.id.value } shouldContainExactly
                listOf("mm-older-time", "aa-early-id", "zz-late-id")
        }

    @Test
    fun `forGoal ignores another kind of record that shares the id, and an unknown goal is empty`() =
        runSuspending {
            kit.initialise()
            val fund = goal("Emergency fund")
            val own = goalTrail(fund.meta.id.value)
            val at = Instant.parse("2030-01-01T00:00:00Z")
            entry("x-category", "category", fund.meta.id.value, at)
            entry("x-budget", "budget", fund.meta.id.value, at)
            entry("x-loan", "loan", fund.meta.id.value, at)

            goalTrail(fund.meta.id.value).map { it.id } shouldContainExactly own.map { it.id }
            own.map { it.action } shouldContainExactly listOf(AuditAction.CREATE)
            goalTrail("no-such-goal") shouldContainExactly emptyList()
        }
}
