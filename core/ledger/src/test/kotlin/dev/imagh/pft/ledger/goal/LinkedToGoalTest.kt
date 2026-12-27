package dev.imagh.pft.ledger.goal

import dev.imagh.pft.ledger.ids.GoalId
import dev.imagh.pft.ledger.transaction.TransactionFixture
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe

/**
 * `TransactionRepository.linkedToGoal` as the in-memory fake answers it, over links made by the real [GoalLinks].
 * The Room implementation has the same cases in the app's `RoomTransactionRepositoryTest`.
 */
class LinkedToGoalTest :
    FunSpec({
        test("lists the goal's live rows with their budgets, a transfer once, and no other goal's") {
            val f = TransactionFixture().start()

            suspend fun goal(name: String) =
                f.kit.goals
                    .create(aGoalDraft(name = name))
                    .meta.id

            suspend fun expense() =
                f.service
                    .create(f.draft())
                    .transaction.meta.id
            val trip = goal("Emergency fund")
            val car = goal("Car")
            val budget = f.budget("trip")
            val kept =
                f.service
                    .create(f.draft(budgetIds = setOf(budget)))
                    .transaction.meta.id
            val gone = expense()
            val other = expense()
            expense()
            val transfer =
                f.transfers.create(f.transferDraft(f.account.meta.id, f.newAccount("Savings").meta.id))
            val outLeg = transfer.out.transaction.meta.id
            listOf(kept, gone, outLeg).forEach { f.kit.goalLinks.link(it, trip) }
            f.kit.goalLinks.link(other, car)
            f.service.delete(gone)

            val read = f.kit.transactionRepository.linkedToGoal(trip)

            read.map { it.meta.id to it.budgetIds }.sortedBy { it.first.value } shouldBe
                listOf(kept to setOf(budget), transfer.into.transaction.meta.id to emptySet())
                    .sortedBy { it.first.value }
            f.kit.transactionRepository
                .linkedToGoal(car)
                .map { it.meta.id } shouldBe listOf(other)
            f.kit.transactionRepository
                .linkedToGoal(GoalId("nope"))
                .shouldBeEmpty()
        }
    })
