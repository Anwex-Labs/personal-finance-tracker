package dev.imagh.pft.ledger.transaction

import dev.imagh.pft.ledger.goal.GoalDraft
import dev.imagh.pft.ledger.ids.GoalId
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.money.Paise
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import java.time.Duration

/**
 * What [TransactionService] and [TransferService] do with a goal contribution (plan GD4): an edit, a delete and
 * a restore all keep the link, and it does not stop an expense becoming an income. The link is made by the real
 * `GoalLinks`, its only writer.
 */
class TransactionServiceGoalGuardTest :
    FunSpec({
        /** Links [id] to a new goal and returns the goal's id. */
        suspend fun TransactionFixture.linkToGoal(id: TransactionId): GoalId {
            val goal =
                kit.goals
                    .create(GoalDraft("Emergency fund", Paise(1_00_000_00)))
                    .meta.id
            kit.goalLinks.link(id, goal)
            kit.clock.advance(Duration.ofMinutes(5))
            return goal
        }

        suspend fun linked(): Triple<TransactionFixture, TransactionWithLines, GoalId> {
            val f = TransactionFixture().start()
            val id =
                f.service
                    .create(f.draft())
                    .transaction.meta.id
            val goal = f.linkToGoal(id)
            return Triple(f, f.service.get(id)!!, goal)
        }

        suspend fun linkedTransfer(): Triple<TransactionFixture, Transfer, GoalId> {
            val f = TransactionFixture().start()
            val saved = f.transfers.create(f.transferDraft(f.account.meta.id, f.newAccount("Savings").meta.id))
            val goal = f.linkToGoal(saved.out.transaction.meta.id)
            return Triple(f, f.transfers.get(saved.groupId)!!, goal)
        }

        test("an edit keeps the goal while the amount and title change") {
            val (f, saved, goal) = linked()
            val draft = f.draftOf(saved)

            val edited =
                f.service.edit(
                    saved.transaction.meta.id,
                    draft.copy(
                        amount = Paise(70_000),
                        title = "Market",
                        lines = listOf(draft.lines.single().copy(amount = Paise(70_000))),
                    ),
                )

            edited.transaction.title shouldBe "Market"
            edited.transaction.goalId shouldBe goal
            f.storedTransactions().single().goalId shouldBe goal
        }

        test("an edit that splits the items keeps the goal") {
            val (f, saved, goal) = linked()
            val draft = f.draftOf(saved)
            val line = draft.lines.single()

            val edited =
                f.service.edit(
                    saved.transaction.meta.id,
                    draft.copy(
                        lines =
                            listOf(
                                line.copy(amount = Paise(20_000)),
                                LineDraft(amount = Paise(30_000), categoryId = f.food.meta.id),
                            ),
                    ),
                )

            edited.lines shouldHaveSize 2
            edited.transaction.goalId shouldBe goal
            f.storedTransactions().single().goalId shouldBe goal
        }

        test("a contribution can still swap from an expense to an income, keeping its goal") {
            val (f, saved, goal) = linked()
            val toIncome =
                f.draftOf(saved).let {
                    it.copy(
                        type = TransactionType.INCOME,
                        lines = it.lines.map { line -> line.copy(categoryId = f.salary.meta.id) },
                    )
                }

            val edited = f.service.edit(saved.transaction.meta.id, toIncome)

            edited.transaction.type shouldBe TransactionType.INCOME
            edited.transaction.goalId shouldBe goal
        }

        test("delete and restore keep the goal") {
            val (f, saved, goal) = linked()
            val id = saved.transaction.meta.id

            f.service.delete(id).goalId shouldBe goal
            f.service.restore(id).goalId shouldBe goal
            f.service
                .get(id)!!
                .transaction.goalId shouldBe goal
        }

        test("a transfer edit keeps the goal on the incoming leg and gives the outgoing leg none") {
            val (f, saved, goal) = linkedTransfer()
            val draft =
                f.transferDraft(f.account.meta.id, saved.into.transaction.accountId, amount = 70_000, title = "Top up")

            val edited = f.transfers.edit(saved.groupId, draft)

            edited.into.transaction.title shouldBe "Top up"
            edited.into.transaction.goalId shouldBe goal
            edited.out.transaction.goalId shouldBe null
        }

        test("a transfer whose accounts are swapped keeps the goal on the incoming leg") {
            val (f, saved, goal) = linkedTransfer()
            val from = saved.out.transaction.accountId
            val to = saved.into.transaction.accountId

            val edited = f.transfers.edit(saved.groupId, f.transferDraft(to, from))

            edited.into.transaction.accountId shouldBe from
            edited.into.transaction.goalId shouldBe goal
            edited.out.transaction.goalId shouldBe null
        }

        test("delete and restore of a transfer keep the goal on the incoming leg") {
            val (f, saved, goal) = linkedTransfer()
            val outId = saved.out.transaction.meta.id

            f.service.delete(outId)
            f.service.restore(outId)

            val restored = f.transfers.get(saved.groupId)!!
            restored.into.transaction.goalId shouldBe goal
            restored.out.transaction.goalId shouldBe null
        }
    })
