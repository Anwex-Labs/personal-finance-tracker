package dev.imagh.pft.ledger.goal

import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.audit.AuditSource
import dev.imagh.pft.ledger.audit.FieldChange
import dev.imagh.pft.ledger.ids.GoalId
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.ledger.loan.aDraft
import dev.imagh.pft.ledger.matchers.shouldHaveAudited
import dev.imagh.pft.ledger.transaction.Direction
import dev.imagh.pft.ledger.transaction.LedgerTransaction
import dev.imagh.pft.ledger.transaction.TransactionFixture
import dev.imagh.pft.ledger.transaction.TransactionRepository
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.TransactionWithLines
import dev.imagh.pft.ledger.transaction.Transfer
import dev.imagh.pft.ledger.transaction.shouldRefuse
import dev.imagh.pft.ledger.validation.LedgerError
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import java.time.Duration

/**
 * Linking a transaction to a goal as a contribution and unlinking it (plan GD4, GD5), over the real transaction,
 * transfer and loan services. Every refusal leaves every transaction, line and audit entry as it was; every link
 * changes `goal_id` of one row and nothing else.
 */
class GoalLinksTest :
    FunSpec({
        suspend fun TransactionFixture.goal(name: String = "Emergency fund"): GoalId =
            kit.goals
                .create(aGoalDraft(name = name))
                .meta.id

        /** A started fixture and one goal, with the clock moved on so a link's update time differs. */
        suspend fun started(): Pair<TransactionFixture, GoalId> {
            val f = TransactionFixture().start()
            return f to f.goal()
        }

        suspend fun TransactionFixture.expense(): TransactionWithLines =
            service.create(draft(tagIds = setOf(travel.meta.id)))

        suspend fun TransactionFixture.income(): TransactionWithLines =
            service.create(draft(type = TransactionType.INCOME, categoryId = salary.meta.id))

        suspend fun TransactionFixture.transfer(): Transfer =
            transfers.create(transferDraft(account.meta.id, newAccount("Savings").meta.id))

        fun TransactionWithLines.id() = transaction.meta.id

        fun Transfer.outId() = out.id()

        fun Transfer.inId() = into.id()

        /** The stored transactions by id, the store's order not being part of what is checked. */
        fun TransactionFixture.rows() = storedTransactions().sortedBy { it.meta.id.value }

        fun TransactionFixture.stored(id: TransactionId) = storedTransactions().single { it.meta.id == id }

        /** Runs [call] after a minute and checks it wrote `goal_id` of [row] only, in one audited UPDATE. */
        suspend fun TransactionFixture.shouldChangeOnlyTheGoal(
            row: TransactionId,
            to: GoalId?,
            call: suspend () -> LedgerTransaction,
        ) {
            kit.clock.advance(Duration.ofMinutes(1))
            val rows = rows()
            val lines = storedLines()
            val written = trail.size
            val from = stored(row).goalId

            val returned = call()

            val expected =
                rows.map {
                    if (it.meta.id == row) {
                        it.copy(goalId = to, meta = it.meta.copy(updatedAt = kit.clock.instant()))
                    } else {
                        it
                    }
                }
            rows() shouldBe expected
            returned shouldBe stored(row)
            storedLines() shouldBe lines
            trail.drop(written) shouldHaveSize 1
            trail.shouldHaveAudited(
                "ledger_transaction",
                row.value,
                AuditAction.UPDATE,
                changes = mapOf("goal_id" to FieldChange(from?.value, to?.value)),
                userId = me.user.id,
                deviceId = me.device.id,
                source = AuditSource.MANUAL,
            )
        }

        /** Runs [call], which must write nothing at all. */
        suspend fun TransactionFixture.shouldWriteNothing(call: suspend () -> Unit) {
            kit.clock.advance(Duration.ofMinutes(1))
            val rows = rows()
            val written = trail.toList()

            call()

            rows() shouldBe rows
            trail.toList() shouldBe written
        }

        context("link") {
            test("sets goal_id on an expense in one audited UPDATE") {
                val (f, goal) = started()
                val id = f.expense().id()

                f.shouldChangeOnlyTheGoal(id, goal) { f.kit.goalLinks.link(id, goal) }
                f.stored(id).goalId shouldBe goal
            }

            test("sets goal_id on an income in one audited UPDATE") {
                val (f, goal) = started()
                val id = f.income().id()

                f.shouldChangeOnlyTheGoal(id, goal) { f.kit.goalLinks.link(id, goal) }
                f.stored(id).goalId shouldBe goal
            }

            test("the same goal again writes nothing") {
                val (f, goal) = started()
                val id = f.expense().id()
                val linked = f.kit.goalLinks.link(id, goal)

                f.shouldWriteNothing { f.kit.goalLinks.link(id, goal) shouldBe linked }
            }

            test("another goal moves it in one UPDATE") {
                val (f, goal) = started()
                val car = f.goal("Car")
                val id = f.expense().id()
                f.kit.goalLinks.link(id, goal)

                f.shouldChangeOnlyTheGoal(id, car) { f.kit.goalLinks.link(id, car) }
                f.stored(id).goalId shouldBe car
            }

            test("given a transfer's outgoing leg, the incoming leg carries the link and the outgoing leg none") {
                val (f, goal) = started()
                val transfer = f.transfer()

                f.shouldChangeOnlyTheGoal(transfer.inId(), goal) { f.kit.goalLinks.link(transfer.outId(), goal) }
                f.stored(transfer.inId()).goalId shouldBe goal
                f.stored(transfer.outId()).goalId shouldBe null
            }

            test("given a transfer's incoming leg, that leg carries the link and the outgoing leg none") {
                val (f, goal) = started()
                val transfer = f.transfer()

                f.shouldChangeOnlyTheGoal(transfer.inId(), goal) { f.kit.goalLinks.link(transfer.inId(), goal) }
                f.stored(transfer.outId()).goalId shouldBe null
            }

            test("a transfer linked from one leg is a no-op from the other") {
                val (f, goal) = started()
                val transfer = f.transfer()
                f.kit.goalLinks.link(transfer.inId(), goal)

                f.shouldWriteNothing { f.kit.goalLinks.link(transfer.outId(), goal) }
            }

            test("accepts an EMI and leaves its loan alone") {
                val (f, goal) = started()
                val id = f.expense().id()
                val loan =
                    f.kit.loans
                        .create(aDraft())
                        .meta.id
                f.kit.loanLinks.linkEmi(id, loan)

                f.shouldChangeOnlyTheGoal(id, goal) { f.kit.goalLinks.link(id, goal) }
                f.stored(id).loanId shouldBe loan
                f.stored(id).goalId shouldBe goal
            }
        }

        context("link refusals write no row and no audit entry") {
            test("an archived goal is Archived(goal), also for the goal already linked") {
                val (f, goal) = started()
                val id = f.expense().id()
                val other = f.expense().id()
                f.kit.goalLinks.link(other, goal)
                f.kit.goals.archive(goal)

                f.shouldRefuse<LedgerError.Archived> { f.kit.goalLinks.link(id, goal) }.what shouldBe "goal"
                f.shouldRefuse<LedgerError.Archived> { f.kit.goalLinks.link(other, goal) }
            }

            test("a deleted goal is Deleted(goal)") {
                val (f, goal) = started()
                val id = f.expense().id()
                f.kit.goals.delete(goal)

                f.shouldRefuse<LedgerError.Deleted> { f.kit.goalLinks.link(id, goal) }.what shouldBe "goal"
            }

            test("an unknown goal is NotFound(goal)") {
                val (f, _) = started()
                val id = f.expense().id()

                f.shouldRefuse<LedgerError.NotFound> { f.kit.goalLinks.link(id, GoalId("nope")) }.what shouldBe "goal"
            }

            test("a deleted transaction is Deleted, said before anything about the goal") {
                val (f, goal) = started()
                val id = f.expense().id()
                f.service.delete(id)

                f.shouldRefuse<LedgerError.Deleted> { f.kit.goalLinks.link(id, goal) }.what shouldBe
                    "ledger_transaction"
                f.shouldRefuse<LedgerError.Deleted> { f.kit.goalLinks.link(id, GoalId("nope")) }.what shouldBe
                    "ledger_transaction"
            }

            test("a deleted transfer is Deleted given either leg") {
                val (f, goal) = started()
                val transfer = f.transfer()
                f.service.delete(transfer.outId())

                f.shouldRefuse<LedgerError.Deleted> { f.kit.goalLinks.link(transfer.outId(), goal) }
                f.shouldRefuse<LedgerError.Deleted> { f.kit.goalLinks.link(transfer.inId(), goal) }
            }

            test("an unknown transaction is NotFound") {
                val (f, goal) = started()

                f.shouldRefuse<LedgerError.NotFound> { f.kit.goalLinks.link(TransactionId("nope"), goal) }.what shouldBe
                    "ledger_transaction"
            }

            test("a converted purchase is LoanLinked, said before anything about the goal") {
                val (f, goal) = started()
                val id = f.expense().id()
                val loan =
                    f.kit.loans
                        .create(aDraft())
                        .meta.id
                f.kit.loanLinks.markConverted(id, loan)

                f.shouldRefuse<LedgerError.LoanLinked> { f.kit.goalLinks.link(id, goal) }
                f.shouldRefuse<LedgerError.LoanLinked> { f.kit.goalLinks.link(id, GoalId("nope")) }
            }

            test("an outgoing leg whose group has no incoming leg fails closed") {
                val (f, goal) = started()
                val stray = f.seed(type = TransactionType.TRANSFER, direction = Direction.OUT).id()

                f.shouldRefuse<IllegalStateException> { f.kit.goalLinks.link(stray, goal) }
                f.shouldRefuse<IllegalStateException> { f.kit.goalLinks.unlink(stray) }
            }

            test("a transfer whose incoming leg alone is deleted is refused from the outgoing leg") {
                val (f, goal) = started()
                val transfer = f.transfer()
                f.kit.writer.delete(f.kit.transactionRepository, transfer.inId())

                f.shouldRefuse<LedgerError.Deleted> { f.kit.goalLinks.link(transfer.outId(), goal) }
                f
                    .shouldRefuse<LedgerError.Deleted> {
                        f.kit.goalLinks.link(
                            transfer.outId(),
                            GoalId("nope"),
                        )
                    }.what shouldBe
                    "ledger_transaction"
            }

            test("a transfer whose outgoing leg alone is deleted is refused from the incoming leg") {
                val (f, goal) = started()
                val transfer = f.transfer()
                f.kit.writer.delete(f.kit.transactionRepository, transfer.outId())

                f.shouldRefuse<LedgerError.Deleted> { f.kit.goalLinks.link(transfer.inId(), goal) }.what shouldBe
                    "ledger_transaction"
            }
        }

        context("unlink") {
            test("a transfer with either leg alone deleted is refused from the other, keeping the link") {
                val (f, goal) = started()

                listOf<(Transfer) -> Pair<TransactionId, TransactionId>>(
                    { it.outId() to it.inId() },
                    { it.inId() to it.outId() },
                ).forEachIndexed { index, pick ->
                    val transfer =
                        f.transfers.create(f.transferDraft(f.account.meta.id, f.newAccount("Savings $index").meta.id))
                    f.kit.goalLinks.link(transfer.inId(), goal)
                    val (deleted, given) = pick(transfer)
                    f.kit.writer.delete(f.kit.transactionRepository, deleted)

                    f.shouldRefuse<LedgerError.Deleted> { f.kit.goalLinks.unlink(given) }.what shouldBe
                        "ledger_transaction"
                    f.stored(transfer.inId()).goalId shouldBe goal
                }
            }

            test("clears the link in one audited UPDATE") {
                val (f, goal) = started()
                val id = f.expense().id()
                f.kit.goalLinks.link(id, goal)

                f.shouldChangeOnlyTheGoal(id, null) { f.kit.goalLinks.unlink(id) }
                f.stored(id).goalId shouldBe null
            }

            test("clears a transfer's link on the incoming leg, given either id") {
                val (f, goal) = started()
                val transfer = f.transfer()

                listOf(transfer.outId(), transfer.inId()).forEach { given ->
                    f.kit.goalLinks.link(transfer.inId(), goal)

                    f.shouldChangeOnlyTheGoal(transfer.inId(), null) { f.kit.goalLinks.unlink(given) }
                    f.stored(transfer.inId()).goalId shouldBe null
                }
            }

            test("an unlinked transaction is a no-op that writes nothing") {
                val (f, _) = started()
                val id = f.expense().id()
                val transfer = f.transfer()

                f.shouldWriteNothing {
                    f.kit.goalLinks.unlink(id)
                    f.kit.goalLinks.unlink(transfer.outId())
                }
            }

            test("works after the goal is deleted or archived") {
                val (f, goal) = started()
                val car = f.goal("Car")
                val first = f.expense().id()
                val second = f.expense().id()
                f.kit.goalLinks.link(first, goal)
                f.kit.goalLinks.link(second, car)
                f.kit.goals.delete(goal)
                f.kit.goals.archive(car)

                f.shouldChangeOnlyTheGoal(first, null) { f.kit.goalLinks.unlink(first) }
                f.shouldChangeOnlyTheGoal(second, null) { f.kit.goalLinks.unlink(second) }
            }

            test("a deleted or unknown transaction is refused and nothing is written") {
                val (f, goal) = started()
                val id = f.expense().id()
                f.kit.goalLinks.link(id, goal)
                f.service.delete(id)

                f.shouldRefuse<LedgerError.Deleted> { f.kit.goalLinks.unlink(id) }
                f.shouldRefuse<LedgerError.NotFound> { f.kit.goalLinks.unlink(TransactionId("nope")) }
            }
        }

        context("one snapshot") {
            test("the leg is found, the goal checked and the row written inside one transaction") {
                val (f, goal) = started()
                val transfer = f.transfer()
                val scope = ScopeRecorder(f.kit.store)
                val calls = mutableListOf<Pair<String, Boolean>>()

                fun seen(call: String) = calls.add(call to (scope.depth > 0))
                val transactions =
                    object : TransactionRepository by f.kit.transactionRepository {
                        override suspend fun get(id: TransactionId) =
                            f.kit.transactionRepository
                                .get(id)
                                .also { seen("get") }

                        override suspend fun legsOfGroup(groupId: String) =
                            f.kit.transactionRepository
                                .legsOfGroup(groupId)
                                .also { seen("legs") }

                        override suspend fun update(entity: LedgerTransaction) {
                            seen("update")
                            f.kit.transactionRepository.update(entity)
                        }
                    }
                val goals =
                    object : GoalRepository by f.kit.goalRepository {
                        override suspend fun get(id: GoalId) =
                            f.kit.goalRepository
                                .get(id)
                                .also { seen("goal") }
                    }
                val links = GoalLinks(scope, f.kit.writer, transactions, goals)

                links.link(transfer.outId(), goal)
                links.unlink(transfer.outId())

                calls.filterNot { it.second }.shouldBeEmpty()
                calls.map { it.first }.toSet() shouldBe setOf("get", "legs", "goal", "update")
            }
        }
    })
