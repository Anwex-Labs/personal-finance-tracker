package dev.imagh.pft.app.ui.goals

import dev.imagh.pft.app.data.QueryWorld
import dev.imagh.pft.app.ui.transactions.NameLookups
import dev.imagh.pft.budget.BudgetAssignmentCheck
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.audit.AuditEntry
import dev.imagh.pft.ledger.audit.AuditQueries
import dev.imagh.pft.ledger.goal.GoalOverview
import dev.imagh.pft.ledger.ids.GoalId
import dev.imagh.pft.ledger.query.LedgerEntry
import dev.imagh.pft.ledger.transaction.TransactionLines
import dev.imagh.pft.ledger.transaction.TransactionService
import dev.imagh.pft.ledger.transaction.TransferDraft
import dev.imagh.pft.ledger.transaction.TransferService
import dev.imagh.pft.ledger.tx.TransactionRunner
import dev.imagh.pft.money.Paise
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.Test

/**
 * [GoalDetailReads] (slice G5c, plan GD7) over real Room: a goal's contributions as ledger entries, a transfer as
 * one row, in one transaction.
 */
internal class GoalDetailReadsTest : GoalDetailViewModelTestBase() {
    private fun read(id: String): GoalDetailRead? = blocking { reads.read(GoalId(id), today) }

    /** The real history source, calling [asked] each time it asks the audit trail for a goal's rows. */
    private fun historyNoting(asked: () -> Unit): GoalHistorySource {
        val queries =
            object : AuditQueries by kit.auditQueries {
                override suspend fun forGoal(id: GoalId): List<AuditEntry> {
                    asked()
                    return kit.auditQueries.forGoal(id)
                }
            }
        return GoalHistorySource(queries, kit.identity, kit.recordNames)
    }

    @Test
    fun `an expense, an income and a transfer come as entries newest first, the transfer as one row`() {
        val fund = goal(before = 40_000)
        val expense = contribute(fund, rupees = 1_000, at = QueryWorld.ist(2026, 11, 5))
        val income =
            blocking {
                world.earn(200_000, QueryWorld.ist(2026, 11, 14)).also { link(it.transaction.meta.id, fund) }
            }
        val transfer =
            blocking {
                kit.transfers
                    .create(
                        TransferDraft(
                            world.bank.meta.id,
                            world.savings.meta.id,
                            Paise(800_000),
                            QueryWorld.ist(2026, 12, 5),
                        ),
                    ).also { link(it.out.transaction.meta.id, fund) }
            }

        val read = checkNotNull(read(fund.meta.id.value))

        read.contributions.size shouldBe 3
        val first = read.contributions[0].shouldBeInstanceOf<LedgerEntry.Transfer>()
        first.outgoing.meta.id shouldBe transfer.out.transaction.meta.id
        first.incoming.meta.id shouldBe transfer.into.transaction.meta.id
        val second = read.contributions[1].shouldBeInstanceOf<LedgerEntry.Single>()
        second.transaction.meta.id shouldBe income.transaction.meta.id
        second.lines.map { it.amount } shouldBe listOf(Paise(200_000))
        val third = read.contributions[2].shouldBeInstanceOf<LedgerEntry.Single>()
        third.transaction.meta.id shouldBe expense.transaction.meta.id
        third.lines.map { it.amount } shouldBe listOf(Paise(100_000))
        read.detail.progress.saved shouldBe Paise(5_100_000)
        read.detail.contributionCount shouldBe 3
        read.names.accounts[world.savings.meta.id] shouldBe "SBI"
    }

    @Test
    fun `only the newest twenty four come as entries, and all are counted`() {
        val fund = goal()
        repeat(26) { contribute(fund, rupees = 100, at = QueryWorld.ist(2026, 11, it + 1)) }

        val read = checkNotNull(read(fund.meta.id.value))

        read.contributions.size shouldBe 24
        read.detail.contributionCount shouldBe 26
        read.detail.progress.saved shouldBe Paise(260_000)
    }

    @Test
    fun `an unknown, malformed or deleted goal reads nothing and an archived one is read`() {
        val gone = goal("Gone")
        val kept = goal("Kept")
        blocking {
            kit.goals.delete(gone.meta.id)
            kit.goals.archive(kept.meta.id)
        }

        read("no-such-goal") shouldBe null
        read("' OR 1=1 --") shouldBe null
        read(gone.meta.id.value) shouldBe null
        checkNotNull(read(kept.meta.id.value))
            .detail.goal.meta.isArchived shouldBe true
    }

    @Test
    fun `it is one transaction with the goal, every contribution and the names read inside it`() {
        val fund = goal()
        contribute(fund)
        blocking {
            val transfer =
                kit.transfers.create(
                    TransferDraft(
                        world.bank.meta.id,
                        world.savings.meta.id,
                        Paise(800_000),
                        QueryWorld.ist(2026, 12, 5),
                    ),
                )
            link(transfer.into.transaction.meta.id, fund)
        }
        val calls = mutableListOf<String>()

        /** Notes each transaction a collaborator opens; the outer one also notes where it closes. */
        class Noting(
            private val name: String,
            private val closes: Boolean = false,
        ) : TransactionRunner {
            override suspend fun <T> inTransaction(block: suspend () -> T): T {
                calls += name
                return kit.runner.inTransaction(block).also { if (closes) calls += "close" }
            }
        }
        val lines =
            TransactionLines(
                kit.writer,
                kit.transactionLineRepository,
                kit.categoryRepository,
                kit.tagRepository,
                kit.ids,
                BudgetAssignmentCheck(kit.budgetRepository),
            )
        val logged =
            GoalDetailReads(
                Noting("open", closes = true),
                GoalOverview(Noting("goal"), kit.goalRepository, kit.transactionRepository),
                TransactionService(
                    Noting("single"),
                    kit.writer,
                    kit.transactionRepository,
                    lines,
                    kit.accountRepository,
                    kit.ids,
                ),
                TransferService(
                    Noting("transfer"),
                    kit.writer,
                    kit.transactionRepository,
                    lines,
                    kit.accountRepository,
                    kit.ids,
                ),
                historyNoting { calls += "history" },
            ) {
                calls += "names"
                NameLookups.read(kit.accounts, kit.categories, kit.tags)
            }

        blocking { logged.read(fund.meta.id, today) }

        calls shouldBe listOf("open", "goal", "transfer", "single", "names", "history", "close")
    }

    @Test
    fun `the read carries the goal's own audit rows and the names of who wrote them`() {
        val me = blocking { checkNotNull(kit.identity.currentIdentity()) }
        val fund = goal()
        val trip = goal("Goa trip")
        blocking {
            kit.goals.archive(trip.meta.id)
            kit.goals.archive(fund.meta.id)
        }

        val history = checkNotNull(read(fund.meta.id.value)?.history)

        history.entries.map { it.entityId }.toSet() shouldBe setOf(fund.meta.id.value)
        history.entries.map { it.action }.toSet() shouldBe setOf(AuditAction.CREATE, AuditAction.ARCHIVE)
        history.names.users[me.user.id] shouldBe me.user.displayName
        history.names.devices[me.device.id] shouldBe me.device.label
    }

    @Test
    fun `an id that is no live goal reads nothing from the audit trail`() {
        val gone = goal()
        blocking { kit.goals.delete(gone.meta.id) }
        var asked = 0
        val source = historyNoting { asked++ }
        val counted =
            GoalDetailReads(kit.runner, kit.goalOverview, kit.transactions, kit.transfers, source) {
                NameLookups.read(kit.accounts, kit.categories, kit.tags)
            }

        blocking {
            counted.read(gone.meta.id, today) shouldBe null
            counted.read(GoalId("no-such-goal"), today) shouldBe null
        }

        asked shouldBe 0
    }

    @Test
    fun `a goal with no contributions reads none`() {
        checkNotNull(read(goal().meta.id.value)).contributions.shouldBeEmpty()
    }
}
