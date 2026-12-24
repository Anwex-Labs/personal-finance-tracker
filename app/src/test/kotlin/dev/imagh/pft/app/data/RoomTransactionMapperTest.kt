package dev.imagh.pft.app.data

import dev.imagh.pft.app.data.common.MetaColumns
import dev.imagh.pft.app.data.transaction.LedgerTransactionEntity
import dev.imagh.pft.app.data.transaction.LedgerTransactionMapper
import dev.imagh.pft.app.data.transaction.TransactionLineEntity
import dev.imagh.pft.app.data.transaction.TransactionLineMapper
import dev.imagh.pft.ledger.entity.EntityMeta
import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.DeviceId
import dev.imagh.pft.ledger.ids.GoalId
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.ids.TagId
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.ledger.ids.TransactionLineId
import dev.imagh.pft.ledger.ids.UserId
import dev.imagh.pft.ledger.transaction.Direction
import dev.imagh.pft.ledger.transaction.LedgerTransaction
import dev.imagh.pft.ledger.transaction.TransactionLine
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.TxnSource
import dev.imagh.pft.ledger.transaction.TxnState
import dev.imagh.pft.money.Paise
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import org.junit.Test
import java.time.Instant

/**
 * [LedgerTransactionMapper] and [TransactionLineMapper]: the stored shape of a transaction and its lines.
 * Reading **fails closed** on anything this build does not know (an unknown `type`, `direction`, `state`
 * or `source`) and on a non-positive amount or position, because only the mappers and core write these
 * tables and a stored value outside the rules means corruption or an unsupported future version. Room
 * cannot declare a `CHECK`, so these refusals are the schema's only guard (slice C plan §4). Every message
 * names the column and never the stored value (CLAUDE.md §3.7); the values here are recognisable so a
 * leak would show.
 */
class RoomTransactionMapperTest {
    private val at = Instant.parse("2026-11-01T10:00:00.123Z")
    private val metaColumns =
        MetaColumns("txn-1", at.toEpochMilli(), at.toEpochMilli(), "user-1", "device-1", null, null)

    private val transaction =
        LedgerTransaction(
            meta = EntityMeta(TransactionId("txn-1"), at, at, UserId("user-1"), DeviceId("device-1")),
            type = TransactionType.TRANSFER,
            direction = Direction.IN,
            amount = Paise(123_450),
            occurredAt = Instant.parse("2026-10-31T08:30:00.500Z"),
            accountId = AccountId("acc-1"),
            title = "Chai Point",
            description = "With friends",
            state = TxnState.UNVERIFIED,
            source = TxnSource.RECURRING,
            bankRef = "UTR123456",
            sourceMessageId = "msg-9",
            accountFragment = "4321",
            transferGroupId = "group-1",
        )

    private fun txnRow(
        type: String = "TRANSFER",
        direction: String = "IN",
        amount: Long = 123_450,
        state: String = "UNVERIFIED",
        source: String = "RECURRING",
        loanId: String? = null,
        neutralisedByLoanId: String? = null,
        goalId: String? = null,
    ) = LedgerTransactionEntity(
        meta = metaColumns,
        type = type,
        direction = direction,
        amount = amount,
        occurredAt = Instant.parse("2026-10-31T08:30:00.500Z").toEpochMilli(),
        accountId = "acc-1",
        title = "Chai Point",
        description = "With friends",
        state = state,
        source = source,
        bankRef = "UTR123456",
        sourceMessageId = "msg-9",
        accountFragment = "4321",
        transferGroupId = "group-1",
        loanId = loanId,
        neutralisedByLoanId = neutralisedByLoanId,
        goalId = goalId,
    )

    /** A transaction row read with no budget rows: the budgets come from `budget_transaction`, not the row. */
    private fun read(row: LedgerTransactionEntity) = LedgerTransactionMapper.toModel(row, emptySet())

    private fun failure(read: () -> Unit): String = shouldThrow<IllegalStateException> { read() }.message.orEmpty()

    // Transactions ------------------------------------------------------------------------------

    @Test
    fun `a transaction maps to a row with the documented columns and back`() {
        LedgerTransactionMapper.toRow(transaction) shouldBe txnRow()
        read(txnRow()) shouldBe transaction
    }

    @Test
    fun `the budgets a transaction is read with are the ids it is given, as a set, and the row holds none`() {
        val budgets = setOf(BudgetId("b-2"), BudgetId("b-1"))

        val model = LedgerTransactionMapper.toModel(txnRow(), budgets)

        model.budgetIds shouldBe budgets
        model shouldBe transaction.copy(budgetIds = budgets)
        // `budget_ids` is audited but has no column: the join table holds it, so the row is the same.
        LedgerTransactionMapper.toRow(transaction.copy(budgetIds = budgets)) shouldBe txnRow()
    }

    @Test
    fun `optional columns map to and from null`() {
        val bare =
            transaction.copy(
                title = null,
                description = null,
                bankRef = null,
                sourceMessageId = null,
                accountFragment = null,
                transferGroupId = null,
            )

        val stored = LedgerTransactionMapper.toRow(bare)

        listOf(
            stored.title,
            stored.description,
            stored.bankRef,
            stored.sourceMessageId,
            stored.accountFragment,
            stored.transferGroupId,
        ).all { it == null } shouldBe true
        read(stored) shouldBe bare
    }

    @Test
    fun `every type, direction, state and source this build knows round-trips`() {
        for (type in TransactionType.entries) {
            read(txnRow(type = type.name)).type shouldBe type
        }
        for (direction in Direction.entries) {
            read(txnRow(direction = direction.name)).direction shouldBe direction
        }
        for (state in TxnState.entries) {
            read(txnRow(state = state.name)).state shouldBe state
        }
        for (source in TxnSource.entries) {
            read(txnRow(source = source.name)).source shouldBe source
        }
    }

    @Test
    fun `an unknown type fails closed naming the column, not the value`() {
        val message = failure { read(txnRow(type = "LOAN_SECRET")) }

        message shouldContain "column type"
        message shouldNotContain "LOAN_SECRET"
    }

    @Test
    fun `an unknown type with a link set still fails closed naming the type column`() {
        val message = failure { read(txnRow(type = "LOAN_SECRET", loanId = "loan-SECRET-1")) }

        message shouldContain "column type"
        message shouldNotContain "loan_id"
        message shouldNotContain "SECRET"
    }

    @Test
    fun `an unknown direction fails closed naming the column, not the value`() {
        val message = failure { read(txnRow(direction = "SIDEWAYS_SECRET")) }

        message shouldContain "column direction"
        message shouldNotContain "SIDEWAYS_SECRET"
    }

    @Test
    fun `an unknown state fails closed naming the column, not the value`() {
        val message = failure { read(txnRow(state = "PENDING_SECRET")) }

        message shouldContain "column state"
        message shouldNotContain "PENDING_SECRET"
    }

    @Test
    fun `an unknown source fails closed naming the column, not the value`() {
        val message = failure { read(txnRow(source = "CARRIER_PIGEON_SECRET")) }

        message shouldContain "column source"
        message shouldNotContain "CARRIER_PIGEON_SECRET"
    }

    @Test
    fun `a stored amount of zero or less fails closed naming the column, not the value`() {
        for (stored in listOf(0L, -1L, -987_654L)) {
            val message = failure { read(txnRow(amount = stored)) }

            message shouldContain "column amount"
            message shouldNotContain stored.toString()
        }
    }

    @Test
    fun `the smallest positive amount is accepted`() {
        read(txnRow(amount = 1)).amount shouldBe Paise(1)
    }

    // Loan links (slice F, FD4) ---------------------------------------------------------------------

    private val expense = transaction.copy(type = TransactionType.EXPENSE, direction = Direction.OUT)

    @Test
    fun `an EMI and a converted purchase map their loan column to the row and back`() {
        val emi = expense.copy(loanId = LoanId("loan-1"))
        val converted = expense.copy(neutralisedByLoanId = LoanId("loan-2"))

        LoanLinkRow.of(LedgerTransactionMapper.toRow(emi)) shouldBe LoanLinkRow("loan-1", null)
        LoanLinkRow.of(LedgerTransactionMapper.toRow(converted)) shouldBe LoanLinkRow(null, "loan-2")
        read(txnRow(type = "EXPENSE", direction = "OUT", loanId = "loan-1")) shouldBe emi
        read(txnRow(type = "EXPENSE", direction = "OUT", neutralisedByLoanId = "loan-2")) shouldBe converted
        LoanLinkRow.of(LedgerTransactionMapper.toRow(expense)) shouldBe LoanLinkRow(null, null)
    }

    @Test
    fun `a row with both link columns set fails closed naming both columns, not the loans`() {
        val message =
            failure {
                read(txnRow(type = "EXPENSE", loanId = "loan-SECRET-1", neutralisedByLoanId = "loan-SECRET-2"))
            }

        message shouldContain "column loan_id"
        message shouldContain "column neutralised_by_loan_id"
        message shouldNotContain "SECRET"
    }

    @Test
    fun `an EMI link on a row that is not an expense fails closed naming the column, not the loan`() {
        for (type in listOf("INCOME", "TRANSFER")) {
            val message = failure { read(txnRow(type = type, loanId = "loan-SECRET-1")) }

            message shouldContain "column loan_id"
            message shouldNotContain "SECRET"
        }
    }

    @Test
    fun `a converted-purchase link on a row that is not an expense fails closed naming the column, not the loan`() {
        for (type in listOf("INCOME", "TRANSFER")) {
            val message = failure { read(txnRow(type = type, neutralisedByLoanId = "loan-SECRET-1")) }

            message shouldContain "column neutralised_by_loan_id"
            message shouldNotContain "SECRET"
        }
    }

    /** The two link columns of a row, so a test compares just them. */
    private data class LoanLinkRow(
        val loanId: String?,
        val neutralisedByLoanId: String?,
    ) {
        companion object {
            fun of(row: LedgerTransactionEntity) = LoanLinkRow(row.loanId, row.neutralisedByLoanId)
        }
    }

    // Goal link (slice G, GD4 and GD5) ------------------------------------------------------------------

    @Test
    fun `a goal link maps to the goal_id column and back on an expense, an income and an incoming leg`() {
        val goal = GoalId("goal-1")
        val rows =
            listOf(
                txnRow(type = "EXPENSE", direction = "OUT", goalId = "goal-1") to
                    expense.copy(goalId = goal),
                txnRow(type = "INCOME", direction = "IN", goalId = "goal-1") to
                    expense.copy(type = TransactionType.INCOME, direction = Direction.IN, goalId = goal),
                txnRow(goalId = "goal-1") to transaction.copy(goalId = goal),
            )

        rows.forEach { (row, model) ->
            LedgerTransactionMapper.toRow(model).goalId shouldBe "goal-1"
            read(row) shouldBe model
        }
        LedgerTransactionMapper.toRow(expense).goalId shouldBe null
        read(txnRow(type = "EXPENSE", direction = "OUT")).goalId shouldBe null
    }

    @Test
    fun `an EMI that is also a goal contribution reads back with both links`() {
        val both = expense.copy(loanId = LoanId("loan-1"), goalId = GoalId("goal-1"))

        read(txnRow(type = "EXPENSE", direction = "OUT", loanId = "loan-1", goalId = "goal-1")) shouldBe both
        LedgerTransactionMapper.toRow(both).goalId shouldBe "goal-1"
    }

    @Test
    fun `a goal on an outgoing transfer leg fails closed naming the columns, not the goal`() {
        val message = failure { read(txnRow(direction = "OUT", goalId = "goal-SECRET-1")) }

        message shouldContain "column goal_id"
        message shouldContain "column direction"
        message shouldNotContain "SECRET"
    }

    @Test
    fun `a goal beside a converted purchase link fails closed naming both columns, not the ids`() {
        val message =
            failure {
                read(
                    txnRow(
                        type = "EXPENSE",
                        direction = "OUT",
                        neutralisedByLoanId = "loan-SECRET-1",
                        goalId = "goal-SECRET-2",
                    ),
                )
            }

        message shouldContain "column goal_id"
        message shouldContain "column neutralised_by_loan_id"
        message shouldNotContain "SECRET"
    }

    @Test
    fun `an unknown direction with a goal set still fails closed naming the direction column only`() {
        val message = failure { read(txnRow(direction = "SIDEWAYS_SECRET", goalId = "goal-SECRET-1")) }

        message shouldContain "column direction"
        message shouldNotContain "goal_id"
        message shouldNotContain "SECRET"
    }

    // Lines -------------------------------------------------------------------------------------

    private val line =
        TransactionLine(
            meta = EntityMeta(TransactionLineId("line-1"), at, at, UserId("user-1"), DeviceId("device-1")),
            transactionId = TransactionId("txn-1"),
            position = 2,
            amount = Paise(50_000),
            categoryId = CategoryId("cat-1"),
            note = "Snacks",
            tagIds = setOf(TagId("tag-b"), TagId("tag-a")),
        )

    private fun lineRow(
        position: Int = 2,
        amount: Long = 50_000,
    ) = TransactionLineEntity(
        meta = metaColumns.copy(id = "line-1"),
        transactionId = "txn-1",
        position = position,
        amount = amount,
        categoryId = "cat-1",
        note = "Snacks",
    )

    @Test
    fun `a line maps to a row without its tags, and back with the tags it is given`() {
        TransactionLineMapper.toRow(line) shouldBe lineRow()
        TransactionLineMapper.toModel(lineRow(), line.tagIds) shouldBe line
    }

    @Test
    fun `a line without a category or note maps to and from null`() {
        val bare = line.copy(categoryId = null, note = null, tagIds = emptySet())

        val stored = TransactionLineMapper.toRow(bare)

        stored.categoryId shouldBe null
        stored.note shouldBe null
        TransactionLineMapper.toModel(stored, emptySet()) shouldBe bare
    }

    @Test
    fun `a stored line amount of zero or less fails closed naming the column, not the value`() {
        for (stored in listOf(0L, -1L, -987_654L)) {
            val message = failure { TransactionLineMapper.toModel(lineRow(amount = stored), emptySet()) }

            message shouldContain "column amount"
            message shouldNotContain stored.toString()
        }
    }

    @Test
    fun `a stored line position of zero or less fails closed naming the column, not the value`() {
        for (stored in listOf(0, -1, -4242)) {
            val message = failure { TransactionLineMapper.toModel(lineRow(position = stored), emptySet()) }

            message shouldContain "column position"
            message shouldNotContain stored.toString()
        }
    }

    @Test
    fun `position 1 and amount 1 are accepted`() {
        TransactionLineMapper.toModel(lineRow(position = 1, amount = 1), emptySet()).position shouldBe 1
    }
}
