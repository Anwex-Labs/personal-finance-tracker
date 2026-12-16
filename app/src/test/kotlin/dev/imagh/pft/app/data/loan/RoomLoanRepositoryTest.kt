package dev.imagh.pft.app.data.loan

import android.database.sqlite.SQLiteConstraintException
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.runSuspending
import dev.imagh.pft.ledger.account.AccountDraft
import dev.imagh.pft.ledger.account.AccountType
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.loan.Loan
import dev.imagh.pft.ledger.loan.LoanDraft
import dev.imagh.pft.ledger.transaction.LineDraft
import dev.imagh.pft.ledger.transaction.TransactionDraft
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.money.Paise
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate

/**
 * [RoomLoanRepository] and [LoanMapper] through the real stack: a loan round-trips with every optional part set
 * and unset, `allLive` leaves out a tombstone, a write is audited, and a stored row the mapper refuses fails every
 * read path closed. Room cannot declare a `CHECK`, so the mapper is the schema's only guard (slice F plan §4): each
 * refusal here is its own case, names the **column** and never the stored value (CLAUDE.md §3.7; the values are
 * recognisable so a leak would show). No test relies on the order Room returns rows in.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RoomLoanRepositoryTest {
    private val database = TestDatabase.create()
    private val kit = RoomTestKit(database)
    private val repo = kit.loanRepository

    @After
    fun closeDatabase() = database.close()

    private val full =
        LoanDraft(
            lender = "HDFC Bank",
            name = "Home loan",
            accountFragment = "4321",
            emiAmount = Paise(4_512_300),
            firstEmiDate = LocalDate.of(2019, 4, 5),
            tenureMonths = 240,
            emisBeforeTracking = 92,
            principal = Paise(500_000_000),
            interestRateBps = 850,
        )

    private val bare =
        LoanDraft(lender = "Bajaj Finance", emiAmount = Paise(250_000), firstEmiDate = LocalDate.of(2026, 12, 1))

    /** A stored, valid loan as its row, ready to be corrupted one column at a time. */
    private suspend fun storedRow(): LoanEntity {
        kit.initialise()
        return LoanMapper.toRow(kit.loans.create(full))
    }

    private fun failure(row: LoanEntity): String =
        shouldThrow<IllegalStateException> { LoanMapper.toModel(row) }.message.orEmpty()

    // Round trips ---------------------------------------------------------------------------------

    @Test
    fun `a loan with every part set round-trips and is audited as a create`() =
        runSuspending {
            kit.initialise()

            val created = kit.loans.create(full)

            repo.get(created.meta.id) shouldBe created
            repo.getLive(created.meta.id) shouldBe created
            created.tenureMonths shouldBe 240
            created.interestRateBps shouldBe 850
            kit.trailOf("loan", created.meta.id.value).map { it.action } shouldBe listOf(AuditAction.CREATE)
        }

    @Test
    fun `a loan with no optional part, a zero rate and a closing day round-trips`() =
        runSuspending {
            kit.initialise()
            val created = kit.loans.create(bare.copy(interestRateBps = 0))
            val closed = kit.loans.close(created.meta.id, LocalDate.of(2027, 1, 1))

            repo.get(created.meta.id) shouldBe closed
            closed.closedOn shouldBe LocalDate.of(2027, 1, 1)
            closed.tenureMonths shouldBe null
            closed.principal shouldBe null
            closed.interestRateBps shouldBe 0
        }

    @Test
    fun `an unknown id reads as nothing`() =
        runSuspending {
            kit.initialise()

            repo.get(LoanId("missing")) shouldBe null
            repo.getLive(LoanId("missing")) shouldBe null
        }

    @Test
    fun `allLive gives every live loan, open or closed, and leaves out a tombstone`() =
        runSuspending {
            kit.initialise()
            val a = kit.loans.create(full)
            val b =
                kit.loans.close(
                    kit.loans
                        .create(bare)
                        .meta.id,
                    LocalDate.of(2027, 1, 1),
                )
            val gone = kit.loans.create(bare.copy(lender = "Gone Bank"))
            kit.loans.delete(gone.meta.id)

            repo.allLive().toSet() shouldBe setOf<Loan>(a, b)
            repo.get(gone.meta.id)!!.meta.isDeleted shouldBe true
        }

    @Test
    fun `allLive with no loans is empty`() =
        runSuspending {
            kit.initialise()

            repo.allLive() shouldBe emptyList()
        }

    @Test
    fun `an expense linked to a loan, as an EMI or as a converted purchase, reads back with its link`() =
        runSuspending {
            kit.initialise()
            val loan = kit.loans.create(full)
            val bank = kit.accounts.create(AccountDraft("HDFC", AccountType.BANK, Paise(0)))

            suspend fun expense() =
                kit.transactions
                    .create(
                        TransactionDraft(
                            type = TransactionType.EXPENSE,
                            amount = Paise(500),
                            occurredAt = Instant.parse("2026-12-01T06:30:00Z"),
                            accountId = bank.meta.id,
                            lines = listOf(LineDraft(amount = Paise(500), categoryId = null)),
                        ),
                    ).transaction
            val emi = kit.writer.update(kit.transactionRepository, expense().meta.id) { it.copy(loanId = loan.meta.id) }
            val converted =
                kit.writer.update(kit.transactionRepository, expense().meta.id) {
                    it.copy(neutralisedByLoanId = loan.meta.id)
                }

            kit.transactionRepository.get(emi.meta.id)!!.let {
                it.loanId shouldBe loan.meta.id
                it.neutralisedByLoanId shouldBe null
            }
            kit.transactionRepository.get(converted.meta.id)!!.let {
                it.loanId shouldBe null
                it.neutralisedByLoanId shouldBe loan.meta.id
            }
            // The link is audited as a field of the transaction's update.
            kit
                .trailOf("ledger_transaction", emi.meta.id.value)
                .last()
                .changes.keys shouldBe setOf("loan_id")
        }

    // The link columns point at a loan that exists -------------------------------------------------

    @Test
    fun `a transaction or a rule pointing at a missing loan is refused by the foreign key`() =
        runSuspending {
            kit.initialise()
            val db = database.openHelper.writableDatabase
            val loan = kit.loans.create(full)
            val bank = kit.accounts.create(AccountDraft("HDFC", AccountType.BANK, Paise(0)))

            fun insertTransaction(
                id: String,
                loanId: String?,
                neutralisedBy: String?,
            ) = db.execSQL(
                "INSERT INTO ledger_transaction (id, created_at, updated_at, created_by_user_id, " +
                    "created_on_device_id, type, direction, amount, occurred_at, account_id, state, source, " +
                    "loan_id, neutralised_by_loan_id) VALUES (?, 1, 1, 'u1', 'd1', 'EXPENSE', 'OUT', 500, 1, ?, " +
                    "'VERIFIED', 'MANUAL', ?, ?)",
                arrayOf(id, bank.meta.id.value, loanId, neutralisedBy),
            )

            fun insertRule(
                id: String,
                loanId: String?,
            ) = db.execSQL(
                "INSERT INTO recurring_rule (id, created_at, updated_at, created_by_user_id, " +
                    "created_on_device_id, name, kind, type, amount, account_id, frequency, repeat_every, " +
                    "start_date, mode, status, loan_id) VALUES (?, 1, 1, 'u1', 'd1', 'EMI', 'EMI', 'EXPENSE', " +
                    "450000, ?, 'MONTHLY', 1, '2026-12-05', 'AUTO', 'ACTIVE', ?)",
                arrayOf(id, bank.meta.id.value, loanId),
            )

            shouldThrow<SQLiteConstraintException> { insertTransaction("t0", "missing", null) }
            shouldThrow<SQLiteConstraintException> { insertTransaction("t0", null, "missing") }
            shouldThrow<SQLiteConstraintException> { insertRule("r0", "missing") }
            insertTransaction("t1", loan.meta.id.value, null)
            insertTransaction("t2", null, loan.meta.id.value)
        }

    // The mapper fails closed -----------------------------------------------------------------------

    @Test
    fun `a stored row the mapper refuses fails every read path closed`() =
        runSuspending {
            val row = storedRow()
            database.openHelper.writableDatabase.execSQL(
                "UPDATE loan SET first_emi_date = 'SECRET-7731' WHERE id = ?",
                arrayOf(row.meta.id),
            )

            val id = LoanId(row.meta.id)
            val failures =
                listOf(
                    shouldThrow<IllegalStateException> { repo.get(id) },
                    shouldThrow<IllegalStateException> { repo.getLive(id) },
                    shouldThrow<IllegalStateException> { repo.allLive() },
                )

            failures.forEach {
                it.message.orEmpty() shouldContain "column first_emi_date"
                it.message.orEmpty() shouldNotContain "SECRET-7731"
            }
        }

    @Test
    fun `the row of a valid loan maps back to it`() =
        runSuspending {
            val row = storedRow()

            LoanMapper.toRow(LoanMapper.toModel(row)) shouldBe row
        }

    @Test
    fun `an EMI amount of zero or less fails closed naming the column, not the value`() =
        runSuspending {
            val row = storedRow()
            for (stored in listOf(0L, -1L, -987_654L)) {
                val message = failure(row.copy(emiAmount = stored))

                message shouldContain "column emi_amount"
                message shouldNotContain stored.toString()
            }
        }

    @Test
    fun `an EMI amount above the largest amount fails closed naming the column`() =
        runSuspending {
            val row = storedRow()

            failure(row.copy(emiAmount = Paise.MAX_AMOUNT.value + 1)) shouldContain "column emi_amount"
            LoanMapper.toModel(row.copy(emiAmount = Paise.MAX_AMOUNT.value)).emiAmount shouldBe Paise.MAX_AMOUNT
        }

    @Test
    fun `a principal of zero or less fails closed naming the column, not the value`() =
        runSuspending {
            val row = storedRow()
            for (stored in listOf(0L, -1L, -987_654L)) {
                val message = failure(row.copy(principal = stored))

                message shouldContain "column principal"
                message shouldNotContain stored.toString()
            }
        }

    @Test
    fun `a principal above the largest amount fails closed naming the column`() =
        runSuspending {
            val row = storedRow()

            failure(row.copy(principal = Paise.MAX_AMOUNT.value + 1)) shouldContain "column principal"
        }

    @Test
    fun `a tenure outside 1 to 600 fails closed naming the column, not the value`() =
        runSuspending {
            val row = storedRow().copy(emisBeforeTracking = 0)
            for (stored in listOf(0, -1, 601, 98_765)) {
                val message = failure(row.copy(tenureMonths = stored))

                message shouldContain "column tenure_months"
                message shouldNotContain stored.toString()
            }
            LoanMapper.toModel(row.copy(tenureMonths = 1)).tenureMonths shouldBe 1
            LoanMapper.toModel(row.copy(tenureMonths = 600)).tenureMonths shouldBe 600
        }

    @Test
    fun `a rate outside 0 to 10000 fails closed naming the column, not the value`() =
        runSuspending {
            val row = storedRow()
            for (stored in listOf(-1, 10_001, 98_765)) {
                val message = failure(row.copy(interestRateBps = stored))

                message shouldContain "column interest_rate_bps"
                message shouldNotContain stored.toString()
            }
            LoanMapper.toModel(row.copy(interestRateBps = 0)).interestRateBps shouldBe 0
            LoanMapper.toModel(row.copy(interestRateBps = 10_000)).interestRateBps shouldBe 10_000
        }

    @Test
    fun `EMIs paid before tracking below zero fail closed naming the column, not the value`() =
        runSuspending {
            val row = storedRow()
            for (stored in listOf(-1, -987)) {
                val message = failure(row.copy(emisBeforeTracking = stored))

                message shouldContain "column emis_before_tracking"
                message shouldNotContain stored.toString()
            }
        }

    @Test
    fun `EMIs paid before tracking not fewer than the tenure fail closed naming the column`() =
        runSuspending {
            val row = storedRow().copy(tenureMonths = 240)

            failure(row.copy(emisBeforeTracking = 240)) shouldContain "column emis_before_tracking"
            failure(row.copy(emisBeforeTracking = 241)) shouldContain "column emis_before_tracking"
            LoanMapper.toModel(row.copy(emisBeforeTracking = 239)).emisBeforeTracking shouldBe 239
        }

    @Test
    fun `with no tenure EMIs paid before tracking stop at 600`() =
        runSuspending {
            val row = storedRow().copy(tenureMonths = null)

            failure(row.copy(emisBeforeTracking = 601)) shouldContain "column emis_before_tracking"
            LoanMapper.toModel(row.copy(emisBeforeTracking = 600)).emisBeforeTracking shouldBe 600
        }

    @Test
    fun `an unparsable first EMI date fails closed naming the column, not the value`() =
        runSuspending {
            val message = failure(storedRow().copy(firstEmiDate = "SECRET-7731"))

            message shouldContain "column first_emi_date"
            message shouldNotContain "SECRET-7731"
        }

    @Test
    fun `an unparsable closing date fails closed naming the column, not the value`() =
        runSuspending {
            val message = failure(storedRow().copy(closedOn = "SECRET-7731"))

            message shouldContain "column closed_on"
            message shouldNotContain "SECRET-7731"
        }
}
