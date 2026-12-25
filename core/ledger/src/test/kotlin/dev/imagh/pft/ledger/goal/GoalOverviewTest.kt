package dev.imagh.pft.ledger.goal

import dev.imagh.pft.ledger.entity.EntityMeta
import dev.imagh.pft.ledger.ids.GoalId
import dev.imagh.pft.ledger.transaction.LedgerTransaction
import dev.imagh.pft.ledger.transaction.TransactionFixture
import dev.imagh.pft.ledger.transaction.TransactionRepository
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.tx.TransactionRunner
import dev.imagh.pft.money.Paise
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import java.time.Duration
import java.time.LocalDate

/**
 * The goal reads (plan GD6, GD7) over the real ledger services and links: what the lists and the detail hold, in
 * which order, that each call is one transaction and that a read writes nothing. Progress counts only live linked
 * transactions, so a deleted contribution drops out and a restored one returns.
 */
class GoalOverviewTest :
    FunSpec({
        val today = date(2026, 12, 22)

        /** A started fixture; every test reads through the kit's [GoalOverview]. */
        suspend fun started() = TransactionFixture().start()

        suspend fun TransactionFixture.goal(
            name: String = "Emergency fund",
            draft: GoalDraft = aGoalDraft(name = name),
        ): Goal = kit.goals.create(draft)

        /** An expense of [amount] paise [daysAfter] days after the fixture's start, added to [goal]. */
        suspend fun TransactionFixture.contribution(
            goal: Goal,
            amount: Long = 50_000,
            daysAfter: Long = 0,
        ): LedgerTransaction {
            val at = TransactionFixture.OCCURRED.plus(Duration.ofDays(daysAfter))
            val saved = service.create(draft(amount = amount).copy(occurredAt = at))
            return kit.goalLinks.link(saved.transaction.meta.id, goal.meta.id)
        }

        /** A transfer of [amount] paise added to [goal] through its **outgoing** leg; returns the incoming one. */
        suspend fun TransactionFixture.transferContribution(
            goal: Goal,
            amount: Long,
            daysAfter: Long = 0,
        ): LedgerTransaction {
            val at = TransactionFixture.OCCURRED.plus(Duration.ofDays(daysAfter))
            val pot = newAccount("Pot ${goal.name} $daysAfter")
            val saved = transfers.create(transferDraft(account.meta.id, pot.meta.id, amount).copy(occurredAt = at))
            return kit.goalLinks.link(saved.out.transaction.meta.id, goal.meta.id)
        }

        /** A goal written straight through the writer with a chosen id: names the service would refuse as equal. */
        suspend fun TransactionFixture.seededGoal(
            id: String,
            name: String,
        ): Goal =
            kit.writer.create(kit.goalRepository, GoalId(id)) { meta: EntityMeta<GoalId> ->
                Goal(meta, name, Paise(1_00_000_00), null, Paise.ZERO)
            }

        fun List<GoalSummary>.ids() = map { it.goal.meta.id }

        fun List<LedgerTransaction>.ids() = map { it.meta.id }

        context("lists") {
            test("is empty with no goals") {
                val f = started()

                val lists = f.kit.goalOverview.lists(today)

                lists.active.shouldBeEmpty()
                lists.archived.shouldBeEmpty()
            }

            test("puts active and archived goals in their sections, each with its own contributions counted") {
                val f = started()
                val car = f.goal("Car", aGoalDraft(name = "Car", savedBeforeTracking = Paise(100_000)))
                val trip = f.goal("Trip")
                f.contribution(car, 50_000)
                val salary =
                    f.service.create(
                        f.draft(type = TransactionType.INCOME, amount = 30_000, categoryId = f.salary.meta.id),
                    )
                f.kit.goalLinks.link(salary.transaction.meta.id, car.meta.id)
                val unverified = f.seed()
                f.kit.goalLinks.link(unverified.transaction.meta.id, car.meta.id)
                f.contribution(trip, 70_000)
                f.service.create(f.draft(amount = 999_999))
                val tripNow = f.kit.goals.archive(trip.meta.id)

                val lists = f.kit.goalOverview.lists(today)

                lists.active.map { it.goal } shouldBe listOf(car)
                lists.archived.map { it.goal } shouldBe listOf(tripNow)
                with(lists.active.single().progress) {
                    savedVerified shouldBe Paise(180_000)
                    savedUnverified shouldBe Paise(2_500)
                    saved shouldBe Paise(182_500)
                }
                lists.archived
                    .single()
                    .progress.saved shouldBe Paise(70_000)
            }

            test("counts a transfer once, linked through its outgoing leg") {
                val f = started()
                val goal = f.goal()
                f.transferContribution(goal, 40_000)

                f.kit.goalOverview
                    .lists(today)
                    .active
                    .single()
                    .progress.saved shouldBe Paise(40_000)
            }

            test("a deleted contribution drops out of the progress and a restored one returns") {
                val f = started()
                val goal = f.goal()
                f.contribution(goal, 10_000)
                val expense = f.contribution(goal, 20_000)
                val transfer = f.transferContribution(goal, 40_000)

                suspend fun saved() =
                    f.kit.goalOverview
                        .lists(today)
                        .active
                        .single()
                        .progress.saved

                f.service.delete(expense.meta.id)
                saved() shouldBe Paise(50_000)
                f.service.delete(transfer.meta.id)
                saved() shouldBe Paise(10_000)

                f.service.restore(expense.meta.id)
                f.service.restore(transfer.meta.id)
                saved() shouldBe Paise(70_000)
            }

            test("works progress out for the day asked about") {
                val f = started()
                f.goal(draft = aGoalDraft(targetDate = date(2027, 3, 31)))

                suspend fun monthsLeft(on: LocalDate) =
                    f.kit.goalOverview
                        .lists(on)
                        .active
                        .single()
                        .progress.monthsLeft

                monthsLeft(today) shouldBe 4
                monthsLeft(date(2027, 2, 1)) shouldBe 2
            }

            test("orders each section by name ignoring case") {
                val f = started()
                // Created in neither the wanted order nor its reverse; "Bike" sorts before "axis" by code point.
                val zulu = f.goal("zulu")
                val axis = f.goal("axis")
                val bike = f.goal("Bike")
                val wanted = listOf(axis.meta.id, bike.meta.id, zulu.meta.id)

                f.kit.goalOverview
                    .lists(today)
                    .active
                    .ids() shouldBe wanted

                listOf(zulu, axis, bike).forEach { f.kit.goals.archive(it.meta.id) }
                val lists = f.kit.goalOverview.lists(today)
                lists.active.shouldBeEmpty()
                lists.archived.ids() shouldBe wanted
            }

            test("goals with the same name are ordered by id") {
                val f = started()
                f.seededGoal("b", "home")
                f.seededGoal("c", "Home")
                f.seededGoal("a", "HOME")

                f.kit.goalOverview
                    .lists(today)
                    .active
                    .ids() shouldBe listOf(GoalId("a"), GoalId("b"), GoalId("c"))
            }

            test("leaves out a deleted goal, archived or not, and a restored one returns in its section") {
                val f = started()
                val kept = f.goal("Kept")
                val gone = f.goal("Gone")
                val old = f.goal("Old")
                f.kit.goals.archive(old.meta.id)
                f.kit.goals.delete(gone.meta.id)
                f.kit.goals.delete(old.meta.id)

                val without = f.kit.goalOverview.lists(today)
                without.active.ids() shouldBe listOf(kept.meta.id)
                without.archived.shouldBeEmpty()

                f.kit.goals.restore(gone.meta.id)
                f.kit.goals.restore(old.meta.id)
                val back = f.kit.goalOverview.lists(today)
                back.active.ids() shouldBe listOf(gone.meta.id, kept.meta.id)
                back.archived.ids() shouldBe listOf(old.meta.id)
            }
        }

        context("detail") {
            test("holds the goal, its progress, its contributions newest first and the count") {
                val f = started()
                val goal = f.goal()
                val older = f.contribution(goal, 10_000, daysAfter = 1)
                val newest = f.contribution(goal, 20_000, daysAfter = 9)
                val middle = f.transferContribution(goal, 40_000, daysAfter = 5)
                f.contribution(f.goal("Car"), 90_000, daysAfter = 3)

                val detail = f.kit.goalOverview.detail(goal.meta.id, today)!!

                detail.goal shouldBe goal
                detail.contributions shouldBe listOf(newest, middle, older)
                detail.contributionCount shouldBe 3
                detail.progress.saved shouldBe Paise(70_000)
            }

            test("lists only the newest 24 contributions but counts and totals all of them") {
                val f = started()
                val goal = f.goal()
                // Written in a scrambled order; day d saves (d + 1) x 100 paise, so no subset sums like the whole.
                val written =
                    (0L until 30L)
                        .map { (it * 7) % 30 }
                        .map { f.contribution(goal, amount = (it + 1) * 100, daysAfter = it) }
                val newestFirst = written.sortedByDescending { it.occurredAt }

                val detail = f.kit.goalOverview.detail(goal.meta.id, today)!!

                detail.contributions shouldBe newestFirst.take(24)
                detail.contributions.first().amount shouldBe Paise(3_000)
                detail.contributions.last().amount shouldBe Paise(700)
                detail.contributionCount shouldBe 30
                // 100 + 200 + ... + 3000
                detail.progress.saved shouldBe Paise(46_500)
            }

            test("exactly 24 contributions are all listed") {
                val f = started()
                val goal = f.goal()
                (0L until 24L).forEach { f.contribution(goal, daysAfter = it) }

                val detail = f.kit.goalOverview.detail(goal.meta.id, today)!!

                detail.contributions.size shouldBe 24
                detail.contributionCount shouldBe 24
            }

            test("contributions made at the same moment are ordered by transaction id, ascending") {
                val f = started()
                val goal = f.goal()
                val first = f.contribution(goal, daysAfter = 4)
                val second = f.contribution(goal, daysAfter = 4)
                val third = f.contribution(goal, daysAfter = 4)
                val earlier = f.contribution(goal, daysAfter = 2)

                val detail = f.kit.goalOverview.detail(goal.meta.id, today)!!

                detail.contributions.ids() shouldBe
                    listOf(first, second, third).ids().sortedBy { it.value } + earlier.meta.id
            }

            test("a deleted contribution drops out of the list, count and progress, and a restored one returns") {
                val f = started()
                val goal = f.goal()
                val kept = f.contribution(goal, 10_000, daysAfter = 1)
                val dropped = f.contribution(goal, 20_000, daysAfter = 2)

                f.service.delete(dropped.meta.id)
                val without = f.kit.goalOverview.detail(goal.meta.id, today)!!
                without.contributions shouldBe listOf(kept)
                without.contributionCount shouldBe 1
                without.progress.saved shouldBe Paise(10_000)

                f.service.restore(dropped.meta.id)
                val back = f.kit.goalOverview.detail(goal.meta.id, today)!!
                back.contributions.ids() shouldBe listOf(dropped.meta.id, kept.meta.id)
                back.contributionCount shouldBe 2
                back.progress.saved shouldBe Paise(30_000)
            }

            test("an archived goal has a detail, with its contributions") {
                val f = started()
                val goal = f.goal()
                val contribution = f.contribution(goal)
                val archived = f.kit.goals.archive(goal.meta.id)

                val detail = f.kit.goalOverview.detail(goal.meta.id, today)!!

                detail.goal shouldBe archived
                detail.contributions shouldBe listOf(contribution)
            }

            test("is null for an unknown goal") {
                val f = started()
                f.goal()

                f.kit.goalOverview.detail(GoalId("no-such-goal"), today) shouldBe null
            }

            test("is null for a deleted goal; a restored goal has its detail again") {
                val f = started()
                val goal = f.goal()
                val contribution = f.contribution(goal)
                f.kit.goals.delete(goal.meta.id)

                f.kit.goalOverview.detail(goal.meta.id, today) shouldBe null

                f.kit.goals.restore(goal.meta.id)
                f.kit.goalOverview
                    .detail(goal.meta.id, today)!!
                    .contributions shouldBe listOf(contribution)
            }

            test("works progress out for the day asked about") {
                val f = started()
                val goal = f.goal(draft = aGoalDraft(targetDate = date(2027, 3, 31)))

                f.kit.goalOverview
                    .detail(goal.meta.id, today)!!
                    .progress.targetPassed shouldBe false
                f.kit.goalOverview
                    .detail(goal.meta.id, date(2027, 4, 1))!!
                    .progress.targetPassed shouldBe true
            }
        }

        context("each read") {
            test("is one transaction, with every store read inside it") {
                val f = started()
                val goal = f.goal("Car")
                f.goal("Trip")
                val log = mutableListOf<String>()
                val overview =
                    GoalOverview(
                        LoggingRunner(f.kit.store, log),
                        LoggingGoals(f.kit.goalRepository, log),
                        LoggingTransactions(f.kit.transactionRepository, log),
                    )

                overview.lists(today)
                log shouldBe listOf("open", "goals", "linked", "linked", "close")

                log.clear()
                overview.detail(goal.meta.id, today)
                log shouldBe listOf("open", "goal", "linked", "close")

                log.clear()
                overview.detail(GoalId("no-such-goal"), today)
                log shouldBe listOf("open", "goal", "close")
            }

            test("changes no row and adds no audit entry") {
                val f = started()
                val goal = f.goal("Car")
                val archived = f.goal("Trip")
                f.kit.goals.archive(archived.meta.id)
                f.contribution(goal)
                f.transferContribution(goal, 40_000, daysAfter = 1)
                val goals = f.kit.goalRepository.all()
                val transactions = f.storedTransactions()
                val lines = f.storedLines()
                val entries = f.trail.toList()

                f.kit.goalOverview.lists(today)
                f.kit.goalOverview.detail(goal.meta.id, today)
                f.kit.goalOverview.detail(GoalId("no-such-goal"), today)

                f.kit.goalRepository.all() shouldBe goals
                f.storedTransactions() shouldBe transactions
                f.storedLines() shouldBe lines
                f.trail.toList() shouldBe entries
            }
        }
    })

/** The kit's runner, logging where each transaction opens and closes. */
private class LoggingRunner(
    private val real: TransactionRunner,
    private val log: MutableList<String>,
) : TransactionRunner {
    override suspend fun <T> inTransaction(block: suspend () -> T): T =
        real.inTransaction {
            log += "open"
            block().also { log += "close" }
        }
}

/** The goal store, logging the reads the overview makes. */
private class LoggingGoals(
    private val real: GoalRepository,
    private val log: MutableList<String>,
) : GoalRepository by real {
    override suspend fun allLive(): List<Goal> = real.allLive().also { log += "goals" }

    override suspend fun getLive(id: GoalId): Goal? = real.getLive(id).also { log += "goal" }
}

/** The transaction store, logging the reads of a goal's contributions. */
private class LoggingTransactions(
    private val real: TransactionRepository,
    private val log: MutableList<String>,
) : TransactionRepository by real {
    override suspend fun linkedToGoal(id: GoalId): List<LedgerTransaction> =
        real.linkedToGoal(id).also { log += "linked" }
}
