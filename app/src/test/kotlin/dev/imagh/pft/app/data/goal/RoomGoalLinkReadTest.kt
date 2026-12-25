package dev.imagh.pft.app.data.goal

import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.runSuspending
import dev.imagh.pft.ledger.account.AccountDraft
import dev.imagh.pft.ledger.account.AccountType
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.goal.GoalDraft
import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.ids.GoalId
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.ledger.loan.LoanDraft
import dev.imagh.pft.ledger.query.LedgerEntry
import dev.imagh.pft.ledger.query.TimeWindow
import dev.imagh.pft.ledger.query.TransactionFilter
import dev.imagh.pft.ledger.transaction.LedgerTransaction
import dev.imagh.pft.ledger.transaction.LineDraft
import dev.imagh.pft.ledger.transaction.TransactionDraft
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.TransferDraft
import dev.imagh.pft.money.Paise
import io.kotest.matchers.maps.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

/**
 * `ledger_transaction.goal_id` through the real Room stack: every read path that builds a `LedgerTransaction`
 * carries it (the field has a default, so a path that forgot it would compile and silently drop the link), the
 * link is audited, and the ledger services keep it through an edit, a delete and a restore.
 *
 * The tests set the link directly, as one audited update through the shared write path: what is under test is
 * storage and reading, not the rules about which transaction may be linked (those are core's).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RoomGoalLinkReadTest {
    private val database = TestDatabase.create()
    private val kit = RoomTestKit(database)

    @After
    fun closeDatabase() = database.close()

    private val at = Instant.parse("2026-11-10T08:00:00Z")

    /** One expense (also a loan EMI), one income and one transfer, all linked to one goal (the IN leg only). */
    private class Linked(
        val goal: GoalId,
        val expense: TransactionId,
        val income: TransactionId,
        val outLeg: TransactionId,
        val inLeg: TransactionId,
        val group: String,
    ) {
        /** The goal each transaction should read back with. */
        val expected: Map<TransactionId, GoalId?> =
            mapOf(expense to goal, income to goal, outLeg to null, inLeg to goal)
    }

    private fun draft(
        type: TransactionType,
        account: AccountId,
        title: String,
    ) = TransactionDraft(
        type = type,
        amount = Paise(5_000),
        occurredAt = at,
        accountId = account,
        title = title,
        lines = listOf(LineDraft(amount = Paise(5_000), categoryId = null)),
    )

    private suspend fun link(
        id: TransactionId,
        goal: GoalId,
    ) = kit.writer.update(kit.transactionRepository, id) { it.copy(goalId = goal) }

    private suspend fun seed(): Linked {
        kit.initialise()
        val bank =
            kit.accounts
                .create(AccountDraft("Bank", AccountType.BANK, Paise(0)))
                .meta.id
        val cash =
            kit.accounts
                .create(AccountDraft("Cash", AccountType.CASH, Paise(0)))
                .meta.id
        val goal =
            kit.goals
                .create(GoalDraft("Trip", Paise(1_000_000)))
                .meta.id
        val expense =
            kit.transactions
                .create(draft(TransactionType.EXPENSE, bank, "SIP"))
                .transaction.meta.id
        val income =
            kit.transactions
                .create(draft(TransactionType.INCOME, bank, "Bonus"))
                .transaction.meta.id
        val transfer = kit.transfers.create(TransferDraft(bank, cash, Paise(5_000), at, title = "To savings"))
        val loan =
            kit.loans.create(
                LoanDraft(lender = "HDFC", emiAmount = Paise(5_000), firstEmiDate = LocalDate.of(2026, 11, 5)),
            )
        kit.loanLinks.linkEmi(expense, loan.meta.id)
        val inLeg = transfer.into.transaction.meta.id
        listOf(expense, income, inLeg).forEach { link(it, goal) }
        return Linked(goal, expense, income, transfer.out.transaction.meta.id, inLeg, transfer.groupId)
    }

    private fun goalsOf(transactions: List<LedgerTransaction>) = transactions.associate { it.meta.id to it.goalId }

    /** Every transaction behind [entries], a transfer's two legs included. */
    private fun flatten(entries: List<LedgerEntry>): List<LedgerTransaction> =
        entries.flatMap {
            when (it) {
                is LedgerEntry.Single -> listOf(it.transaction)
                is LedgerEntry.Transfer -> listOf(it.outgoing, it.incoming)
            }
        }

    @Test
    fun `the repository reads carry the goal link`() =
        runSuspending {
            val s = seed()
            val repo = kit.transactionRepository

            goalsOf(s.expected.keys.map { repo.get(it)!! }) shouldContainExactly s.expected
            goalsOf(s.expected.keys.map { repo.getLive(it)!! }) shouldContainExactly s.expected
            goalsOf(repo.legsOfGroup(s.group)) shouldContainExactly mapOf(s.outLeg to null, s.inLeg to s.goal)
            val loan = repo.get(s.expense)!!.loanId!!
            goalsOf(repo.linkedToLoan(loan)) shouldContainExactly mapOf(s.expense to s.goal)
            goalsOf(repo.linkedToGoal(s.goal)) shouldContainExactly s.expected.filterValues { it != null }
        }

    @Test
    fun `the month, search, recent and spending reads carry the goal link`() =
        runSuspending {
            val s = seed()
            val queries = kit.transactionQueries

            val month = queries.month(YearMonth.of(2026, 11), RoomTestKit.ZONE)
            goalsOf(flatten(month.entries)) shouldContainExactly s.expected
            val search = queries.search(TransactionFilter(), RoomTestKit.ZONE)
            goalsOf(flatten(search.entries)) shouldContainExactly s.expected
            goalsOf(flatten(queries.recent(10))) shouldContainExactly s.expected
            val spending = kit.spendingQueries.spendingBetween(TimeWindow.ALL)
            goalsOf(flatten(spending)) shouldContainExactly mapOf(s.expense to s.goal)
        }

    @Test
    fun `a goal_id change is audited as one update of that key alone`() =
        runSuspending {
            val s = seed()

            val trail = kit.trailOf("ledger_transaction", s.inLeg.value)

            trail.map { it.action } shouldBe listOf(AuditAction.CREATE, AuditAction.UPDATE)
            trail.last().changes.keys shouldBe setOf("goal_id")
            trail
                .last()
                .changes
                .getValue("goal_id")
                .new shouldBe s.goal.value
        }

    @Test
    fun `editing, deleting and restoring keep the goal link`() =
        runSuspending {
            val s = seed()
            val repo = kit.transactionRepository
            val bank = repo.get(s.income)!!.accountId

            kit.transactions.edit(s.income, draft(TransactionType.INCOME, bank, "Annual bonus"))
            val cash = repo.get(s.inLeg)!!.accountId
            kit.transfers.edit(s.group, TransferDraft(bank, cash, Paise(6_000), at, title = "Moved more"))
            kit.transactions.delete(s.inLeg)
            repo.get(s.inLeg)!!.goalId shouldBe s.goal
            kit.transactions.restore(s.inLeg)

            repo.get(s.income)!!.title shouldBe "Annual bonus"
            repo.get(s.inLeg)!!.amount shouldBe Paise(6_000)
            goalsOf(listOf(s.income, s.inLeg, s.outLeg).map { repo.get(it)!! }) shouldContainExactly
                mapOf(s.income to s.goal, s.inLeg to s.goal, s.outLeg to null)
        }
}
