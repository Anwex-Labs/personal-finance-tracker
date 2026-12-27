package dev.imagh.pft.app.ui.transactions

import dev.imagh.pft.R
import dev.imagh.pft.app.data.QueryWorld.Companion.ist
import dev.imagh.pft.app.data.QueryWorld.Companion.rs
import dev.imagh.pft.app.log.EntityAction
import dev.imagh.pft.app.log.SafeLog
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.app.testing.awaitSettled
import dev.imagh.pft.app.ui.loans.LoanPick
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.goal.Goal
import dev.imagh.pft.ledger.goal.GoalDraft
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.ledger.loan.Loan
import dev.imagh.pft.ledger.loan.LoanDraft
import dev.imagh.pft.ledger.transaction.LineDraft
import dev.imagh.pft.ledger.transaction.TransactionDraft
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.TransferDraft
import dev.imagh.pft.money.Paise
import io.kotest.matchers.shouldBe
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.time.LocalDate

/**
 * [TransactionDetailViewModel]'s goal side (slice G6b, plan GD4, GD5, GD12) over real in-memory Room: the "Goal"
 * fact and the goal actions a transaction offers, the picker's active goals, Add and Remove through `GoalLinks`
 * (what they write and audit, what a stale screen is told, what a failure logs), and the Undo of a goal deleted
 * from a detail opened from here. "Now" is 2026-11-15 10:00 in `Asia/Kolkata`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TransactionDetailGoalTest {
    private val h = EditHarness()
    private val world get() = h.world

    @Before
    fun start() {
        h.start()
        ShadowLog.clear()
    }

    @After
    fun close() = h.close()

    private fun open(raw: String): TransactionDetailViewModel {
        val store =
            DetailStore(
                h.kit.transactions,
                h.kit.transfers,
                h.kit.runner,
                { NameLookups.read(h.kit.accounts, h.kit.categories, h.kit.tags) },
                HistorySource(h.kit.auditQueries, h.kit.identity, h.kit.recordNames, h.kit.budgetNames),
                DetailLinks(
                    DetailLoans(h.kit.loanLinks, h.kit.loans, h.kit.loanOverview),
                    DetailGoals(h.kit.goalLinks, h.kit.goals, h.kit.goalOverview),
                ),
            )
        return TransactionDetailViewModel(store, { h.now }, raw).also { awaitMain { it.state.value.loaded } }
    }

    private fun goal(name: String): Goal = h.blocking { h.kit.goals.create(GoalDraft(name, Paise(rs(100_000)))) }

    private fun loan(): Loan =
        h.blocking {
            h.kit.loans.create(
                LoanDraft(
                    "HDFC Bank",
                    "Home loan",
                    emiAmount = Paise(rs(2_500)),
                    firstEmiDate = LocalDate.of(2026, 12, 5),
                ),
            )
        }

    private fun expense(type: TransactionType = TransactionType.EXPENSE): String =
        h.blocking {
            h.kit.transactions
                .create(
                    TransactionDraft(
                        type,
                        Paise(rs(500)),
                        ist(2026, 11, 14, 9),
                        world.bank.meta.id,
                        title = "Phone",
                        lines = listOf(LineDraft(null, Paise(rs(500)), null)),
                    ),
                ).transaction.meta.id.value
        }

    /** A transfer's two ids: the outgoing leg's, then the incoming leg's. */
    private fun transfer(): Pair<String, String> =
        h.blocking {
            val moved =
                h.kit.transfers.create(
                    TransferDraft(
                        world.bank.meta.id,
                        world.savings.meta.id,
                        Paise(rs(100)),
                        ist(2026, 11, 14, 9),
                        "Move",
                    ),
                )
            moved.out.transaction.meta.id.value to moved.into.transaction.meta.id.value
        }

    private fun link(
        id: String,
        goal: Goal,
    ) = h.blocking { h.kit.goalLinks.link(TransactionId(id), goal.meta.id) }

    private fun trail(id: String) = h.blocking { h.kit.trailOf("ledger_transaction", id) }

    private fun stored(id: String) = checkNotNull(h.blocking { h.kit.transactionRepository.get(TransactionId(id)) })

    private fun logLines() = ShadowLog.getLogs().filter { it.tag == SafeLog.TAG }.map { it.msg }

    /** The picker's choice for [goal] with nothing counted towards it yet. */
    private fun choice(goal: Goal) =
        GoalChoice(goal.meta.id.value, goal.name, Paise.ZERO, goal.targetAmount, reached = false)

    private fun TransactionDetailViewModel.goalActions() = state.value.detail!!.goalActions

    private fun TransactionDetailViewModel.loanActions() = state.value.detail!!.loanActions

    // --- What the detail offers

    @Test
    fun `an expense, an income and both legs of a transfer offer Add to goal and list the active goals by name`() {
        val trip = goal("trip")
        val car = goal("Car")
        val old = goal("Archived one")
        val gone = goal("Gone one")
        h.blocking {
            h.kit.goals.archive(old.meta.id)
            h.kit.goals.delete(gone.meta.id)
        }
        val moved = transfer()

        listOf(expense(), expense(TransactionType.INCOME), moved.first, moved.second).forEach { id ->
            val state = open(id).state.value

            state.detail!!.goalActions shouldBe listOf(EntityAction.LINK_GOAL)
            state.detail!!.goalId shouldBe null
            state.goalFact shouldBe null
            // Active only, by name ignoring case.
            state.goalChoices shouldBe listOf(choice(car), choice(trip))
        }
    }

    @Test
    fun `a converted purchase offers no goal action and reads no choices`() {
        goal("Car")
        val id = expense()
        h.blocking { h.kit.loanLinks.markConverted(TransactionId(id), loan().meta.id) }

        val state = open(id).state.value

        state.detail!!.goalActions shouldBe emptyList()
        state.goalFact shouldBe null
        state.goalChoices shouldBe emptyList()
    }

    @Test
    fun `a goal-linked expense still offers Link to a loan but not Converted to EMI`() {
        val car = goal("Car")
        val id = expense()
        link(id, car)

        val vm = open(id)

        vm.loanActions() shouldBe listOf(EntityAction.LINK_LOAN)
        vm.goalActions() shouldBe listOf(EntityAction.UNLINK_GOAL)
        vm.state.value.goalChoices shouldBe emptyList()
    }

    @Test
    fun `an EMI can count towards a goal`() {
        val car = goal("Car")
        val id = expense()
        h.blocking { h.kit.loanLinks.linkEmi(TransactionId(id), loan().meta.id) }
        val vm = open(id)
        vm.goalActions() shouldBe listOf(EntityAction.LINK_GOAL)

        vm.link(DetailLink.Goal(car.meta.id.value))
        awaitMain { vm.state.value.goalFact != null }

        stored(id).goalId shouldBe car.meta.id
        vm.loanActions() shouldBe listOf(EntityAction.UNLINK_LOAN)
    }

    @Test
    fun `an archived goal is still named and tappable`() {
        val car = goal("Car")
        val id = expense()
        link(id, car)
        h.blocking { h.kit.goals.archive(car.meta.id) }

        val state = open(id).state.value

        state.goalFact shouldBe GoalFact(car.meta.id.value, "Car")
        state.goalFact!!.tappable shouldBe true
    }

    @Test
    fun `a deleted goal has no name, is not tappable, carries its id and still offers Remove`() {
        val car = goal("Car")
        val id = expense()
        link(id, car)
        h.blocking { h.kit.goals.delete(car.meta.id) }

        val vm = open(id)

        vm.state.value.goalFact shouldBe GoalFact(car.meta.id.value, null)
        vm.state.value.goalFact!!
            .tappable shouldBe false
        vm.goalActions() shouldBe listOf(EntityAction.UNLINK_GOAL)

        vm.unlink(LinkKind.GOAL)
        awaitMain { vm.state.value.goalFact == null }

        stored(id).goalId shouldBe null
        vm.state.value.failedAction shouldBe null
    }

    // --- Add and Remove

    @Test
    fun `adding an expense writes its goal id, audits one update, shows the fact and counts towards the goal`() {
        val car = goal("Car")
        val id = expense()
        val vm = open(id)
        ShadowLog.clear()

        vm.link(DetailLink.Goal(car.meta.id.value))
        awaitMain { vm.state.value.goalFact != null }

        stored(id).goalId shouldBe car.meta.id
        val last = trail(id).last()
        last.action shouldBe AuditAction.UPDATE
        last.changes.keys shouldBe setOf("goal_id")
        vm.state.value.goalFact shouldBe GoalFact(car.meta.id.value, "Car")
        vm.goalActions() shouldBe listOf(EntityAction.UNLINK_GOAL)
        vm.state.value.history!!
            .names.goals shouldBe mapOf(car.meta.id.value to "Car")
        h
            .blocking { h.kit.goalOverview.detail(car.meta.id, LocalDate.of(2026, 11, 15)) }!!
            .progress.saved shouldBe Paise(rs(500))
        vm.state.value.busy shouldBe false
        logLines() shouldBe emptyList()
    }

    @Test
    fun `a transfer shows one link from either leg, written on the incoming leg only`() {
        val car = goal("Car")
        val (out, into) = transfer()
        val vm = open(out)

        vm.link(DetailLink.Goal(car.meta.id.value))
        awaitMain { vm.state.value.goalFact != null }

        stored(into).goalId shouldBe car.meta.id
        stored(out).goalId shouldBe null
        listOf(vm, open(into), open(out)).forEach {
            it.state.value.detail!!
                .goalId shouldBe car.meta.id
            it.state.value.goalFact shouldBe GoalFact(car.meta.id.value, "Car")
            it.goalActions() shouldBe listOf(EntityAction.UNLINK_GOAL)
        }

        vm.unlink(LinkKind.GOAL)
        awaitMain { vm.state.value.goalFact == null }

        stored(into).goalId shouldBe null
    }

    @Test
    fun `removing clears the link, audits it and offers Add and the choices again`() {
        val car = goal("Car")
        val id = expense()
        link(id, car)
        val vm = open(id)

        vm.unlink(LinkKind.GOAL)
        awaitMain { vm.state.value.goalFact == null }

        stored(id).goalId shouldBe null
        trail(id).last().changes.keys shouldBe setOf("goal_id")
        vm.goalActions() shouldBe listOf(EntityAction.LINK_GOAL)
        vm.loanActions() shouldBe listOf(EntityAction.LINK_LOAN, EntityAction.CONVERT)
        vm.state.value.goalChoices shouldBe listOf(choice(car))
    }

    @Test
    fun `a goal action the transaction does not offer is ignored, so nothing is written, refused or shown`() {
        val car = goal("Car")
        val trip = goal("Trip")
        val linked = expense()
        val converted = expense()
        link(linked, car)
        h.blocking { h.kit.loanLinks.markConverted(TransactionId(converted), loan().meta.id) }
        val before = h.auditRows()

        // Were these not gated, core would move the first link and refuse the second (LoanLinked).
        val ignored =
            listOf(linked, converted).map { id ->
                open(id).also { it.link(DetailLink.Goal(trip.meta.id.value)) }
            }
        awaitMain { true }
        h.database.awaitSettled()

        h.auditRows() shouldBe before
        ignored.forEach {
            it.state.value.refusal shouldBe null
            it.state.value.failedAction shouldBe null
            it.state.value.busy shouldBe false
        }
    }

    // --- Stale screens and failures

    @Test
    fun `a goal archived since the picker was read is refused, nothing is written or logged`() {
        val car = goal("Car")
        val id = expense()
        val vm = open(id)
        h.blocking { h.kit.goals.archive(car.meta.id) }
        val before = h.auditRows()
        ShadowLog.clear()

        vm.link(DetailLink.Goal(car.meta.id.value))
        // The refusal is shown at once and the screen then reads again, which drops the goal from the picker.
        awaitMain {
            vm.state.value.refusal != null &&
                vm.state.value.goalChoices
                    .isEmpty()
        }

        vm.state.value.refusal shouldBe R.string.transaction_goal_archived
        vm.state.value.notFound shouldBe false
        vm.state.value.failedAction shouldBe null
        vm.state.value.busy shouldBe false
        vm.state.value.goalChoices shouldBe emptyList()
        stored(id).goalId shouldBe null
        h.auditRows() shouldBe before
        logLines() shouldBe emptyList()

        vm.failureShown()
        vm.state.value.refusal shouldBe null
    }

    @Test
    fun `a goal deleted meanwhile, or an id that is no goal, is said to be gone and the screen stays`() {
        val car = goal("Car")
        val id = expense()
        val stale = open(id)
        val hostile = open(id)
        h.blocking { h.kit.goals.delete(car.meta.id) }
        val before = h.auditRows()
        ShadowLog.clear()

        stale.link(DetailLink.Goal(car.meta.id.value))
        hostile.link(DetailLink.Goal("not-a-goal"))
        awaitMain { stale.state.value.refusal != null && hostile.state.value.refusal != null }

        listOf(stale, hostile).forEach {
            it.state.value.refusal shouldBe R.string.goals_not_found
            it.state.value.notFound shouldBe false
            it.state.value.failedAction shouldBe null
        }
        h.auditRows() shouldBe before
        logLines() shouldBe emptyList()
    }

    @Test
    fun `a purchase converted meanwhile cannot be added, and a contribution made meanwhile cannot be converted`() {
        val car = goal("Car")
        val home = loan()
        val converted = expense()
        val contribution = expense()
        val staleConverted = open(converted)
        val staleContribution = open(contribution)
        h.blocking { h.kit.loanLinks.markConverted(TransactionId(converted), home.meta.id) }
        link(contribution, car)
        val before = h.auditRows()
        ShadowLog.clear()

        staleConverted.link(DetailLink.Goal(car.meta.id.value))
        staleContribution.link(DetailLink.Loan(LoanPick.Convert, home.meta.id.value))
        awaitMain { staleConverted.state.value.refusal != null && staleContribution.state.value.refusal != null }

        staleConverted.state.value.refusal shouldBe R.string.error_loan_linked
        staleContribution.state.value.refusal shouldBe R.string.error_goal_linked
        staleContribution.state.value.failedAction shouldBe null
        stored(converted).goalId shouldBe null
        stored(contribution).neutralisedByLoanId shouldBe null
        h.auditRows() shouldBe before
        logLines() shouldBe emptyList()
    }

    @Test
    fun `a transaction deleted meanwhile ends in not found when added to a goal`() {
        val car = goal("Car")
        val id = expense()
        val vm = open(id)
        h.blocking { h.kit.transactions.delete(TransactionId(id)) }
        ShadowLog.clear()

        vm.link(DetailLink.Goal(car.meta.id.value))
        awaitMain { vm.state.value.notFound }

        vm.state.value.refusal shouldBe null
        vm.state.value.failedAction shouldBe null
        logLines() shouldBe emptyList()
    }

    @Test
    fun `an unexpected failure writes nothing, shows the fixed failure for that action and logs only the enums`() {
        val car = goal("Car")
        val plain = expense()
        val linked = expense()
        link(linked, car)
        val plainVm = open(plain)
        val linkedVm = open(linked)
        h.failure = IllegalStateException("disk full: Car 100,000")
        val before = h.auditRows()
        ShadowLog.clear()

        plainVm.link(DetailLink.Goal(car.meta.id.value))
        awaitMain { plainVm.state.value.failedAction == EntityAction.LINK_GOAL }
        linkedVm.unlink(LinkKind.GOAL)
        awaitMain { linkedVm.state.value.failedAction == EntityAction.UNLINK_GOAL }

        stored(plain).goalId shouldBe null
        stored(linked).goalId shouldBe car.meta.id
        h.auditRows() shouldBe before
        logLines() shouldBe
            listOf(
                "entity_action_failed kind=TRANSACTION action=LINK_GOAL",
                "entity_action_failed kind=TRANSACTION action=UNLINK_GOAL",
            )
    }

    // --- Undo of a goal deleted from a detail opened here

    private fun goalTrail(goal: Goal) = h.blocking { h.kit.trailOf("goal", goal.meta.id.value) }.map { it.action }

    @Test
    fun `restoring a goal deleted meanwhile brings it back, audited, and the fact names it again`() {
        val car = goal("Car")
        val id = expense()
        link(id, car)
        h.blocking { h.kit.goals.delete(car.meta.id) }
        val vm = open(id)

        vm.restoreGoal(car.meta.id.value)
        awaitMain { vm.state.value.goalFact == GoalFact(car.meta.id.value, "Car") }

        vm.state.value.goalFact shouldBe GoalFact(car.meta.id.value, "Car")
        goalTrail(car).last() shouldBe AuditAction.RESTORE
    }

    @Test
    fun `restoring a goal reads the choices again`() {
        val car = goal("Car")
        h.blocking { h.kit.goals.delete(car.meta.id) }
        val vm = open(expense())
        vm.state.value.goalChoices shouldBe emptyList()

        vm.restoreGoal(car.meta.id.value)
        awaitMain {
            vm.state.value.goalChoices
                .isNotEmpty()
        }

        vm.state.value.goalChoices shouldBe listOf(choice(car))
    }

    @Test
    fun `a restore of a blank or unknown id, or of a goal whose name was taken, writes and logs nothing`() {
        val car = goal("Car")
        h.blocking { h.kit.goals.delete(car.meta.id) }
        goal("Car")
        val vm = open(expense())
        val before = h.auditRows()
        ShadowLog.clear()

        vm.restoreGoal("")
        vm.restoreGoal("not-a-goal")
        vm.restoreGoal(car.meta.id.value)
        awaitMain { true }
        h.database.awaitSettled()

        h.auditRows() shouldBe before
        vm.state.value.failedAction shouldBe null
        logLines() shouldBe emptyList()
    }

    @Test
    fun `a restore that fails unexpectedly shows the fixed failure and logs the goal and the action only`() {
        val car = goal("Car")
        h.blocking { h.kit.goals.delete(car.meta.id) }
        val vm = open(expense())
        h.failure = IllegalStateException("disk full: Car 100,000")
        val before = h.auditRows()
        ShadowLog.clear()

        vm.restoreGoal(car.meta.id.value)
        awaitMain { vm.state.value.failedAction == EntityAction.RESTORE }

        h.auditRows() shouldBe before
        logLines() shouldBe listOf("entity_action_failed kind=GOAL action=RESTORE")
    }
}
