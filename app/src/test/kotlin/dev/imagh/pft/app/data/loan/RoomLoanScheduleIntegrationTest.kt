package dev.imagh.pft.app.data.loan

import dev.imagh.pft.app.data.audit.RoomAuditLog
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.runSuspending
import dev.imagh.pft.ledger.account.Account
import dev.imagh.pft.ledger.account.AccountDraft
import dev.imagh.pft.ledger.account.AccountType
import dev.imagh.pft.ledger.audit.AuditEntry
import dev.imagh.pft.ledger.audit.AuditLog
import dev.imagh.pft.ledger.loan.LoanDraft
import dev.imagh.pft.ledger.transaction.LineDraft
import dev.imagh.pft.ledger.transaction.TransactionDraft
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.OccurrenceState
import dev.imagh.pft.recurring.RuleKind
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.RuleStatus
import dev.imagh.pft.recurring.loan.EmiSchedule
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate

/**
 * A loan and its EMI schedule through the real stack (slice F5a): `AppServices.loanSchedules` over the Room
 * repositories and in-memory SQLite. Every claim is on **rows** (loan, rule, occurrence and audit-entry counts),
 * never on calls. It proves what the fake runner cannot: a refusal or a store failure part-way through a call rolls
 * the **whole** Room transaction back, loan row and audit entries included.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RoomLoanScheduleIntegrationTest {
    private val database = TestDatabase.create()
    private val audit = FailingRuleAudit(RoomAuditLog(database.auditDao()))
    private val kit = RoomTestKit(database, auditLog = audit)
    private val schedules = kit.loanSchedules
    private lateinit var bank: Account

    /** A loan whose first EMI is the 5th of June 2026, for 24 EMIs, none paid before. */
    private val june =
        LoanDraft(
            lender = "HDFC Bank",
            emiAmount = Paise(45_000_00),
            firstEmiDate = LocalDate.of(2026, 6, 5),
            tenureMonths = 24,
        )

    /** The schedule under test: unattended EMIs from [bank]. */
    private fun schedule() = EmiSchedule(bank.meta.id, RuleMode.AUTO)

    @Before
    fun setUp() =
        runSuspending {
            kit.initialise()
            kit.categories.seedDefaults()
            bank = kit.accounts.create(AccountDraft("HDFC", AccountType.BANK, Paise(0)))
        }

    @After
    fun closeDatabase() = database.close()

    @Test
    fun `create, close, reopen, delete and restore keep the loan and its rule in step`() =
        runSuspending {
            val created = LocalDate.of(2026, 6, 10)
            val loan = schedules.create(june, schedule(), null, created)
            val rule = schedules.scheduleOf(loan.meta.id)!!
            rule.kind shouldBe RuleKind.EMI
            rule.loanId shouldBe loan.meta.id
            rule.startDate shouldBe LocalDate.of(2026, 6, 5)
            rule.maxCount shouldBe 24
            count("loan") shouldBe 1
            count("recurring_rule") shouldBe 1

            schedules.close(loan.meta.id, LocalDate.of(2026, 7, 20))
            kit.loanRepository.get(loan.meta.id)!!.closedOn shouldBe LocalDate.of(2026, 7, 20)
            schedules.scheduleOf(loan.meta.id)!!.status shouldBe RuleStatus.CANCELLED

            schedules.reopen(loan.meta.id, LocalDate.of(2026, 9, 20))
            kit.loanRepository.get(loan.meta.id)!!.closedOn shouldBe null
            schedules.scheduleOf(loan.meta.id)!!.status shouldBe RuleStatus.ACTIVE
            kit.occurrenceRepository
                .forRule(rule.meta.id)
                .filter { it.state == OccurrenceState.SKIPPED }
                .map { it.dueDate }
                .sorted() shouldBe listOf(LocalDate.of(2026, 8, 5), LocalDate.of(2026, 9, 5))

            schedules.delete(loan.meta.id)
            kit.loanRepository
                .get(loan.meta.id)!!
                .meta.isDeleted shouldBe true
            kit.recurringRuleRepository
                .rulesOfLoan(loan.meta.id)
                .single()
                .meta.isDeleted shouldBe true
            schedules.scheduleOf(loan.meta.id) shouldBe null

            schedules.restore(loan.meta.id)
            kit.loanRepository
                .get(loan.meta.id)!!
                .meta.isDeleted shouldBe false
            schedules.scheduleOf(loan.meta.id) shouldBe kit.recurringRuleRepository.rulesOfLoan(loan.meta.id).single()
            kit.trailOf("recurring_rule", rule.meta.id.value).map { it.action.name } shouldBe
                listOf("CREATE", "UPDATE", "UPDATE", "DELETE", "RESTORE")
        }

    @Test
    fun `a rule that is refused leaves no loan row and no audit entry`() =
        runSuspending {
            val entries = count("audit_entry")
            val tooOld = june.copy(firstEmiDate = LocalDate.of(2024, 1, 5), tenureMonths = 12)

            shouldThrow<LedgerError.InvalidRange> {
                schedules.create(
                    tooOld,
                    schedule(),
                    null,
                    LocalDate.of(2026, 6, 10),
                )
            }

            count("loan") shouldBe 0
            count("recurring_rule") shouldBe 0
            count("audit_entry") shouldBe entries
        }

    @Test
    fun `a purchase that cannot be converted leaves no loan, no rule and no audit entry`() =
        runSuspending {
            val salary =
                kit.transactions
                    .create(
                        TransactionDraft(
                            type = TransactionType.INCOME,
                            amount = Paise(10_000),
                            occurredAt = Instant.parse("2026-06-01T06:30:00Z"),
                            accountId = bank.meta.id,
                            lines = listOf(LineDraft(amount = Paise(10_000), categoryId = null)),
                        ),
                    ).transaction
            val entries = count("audit_entry")

            shouldThrow<LedgerError.NotLinkable> {
                schedules.create(june, schedule(), salary.meta.id, LocalDate.of(2026, 6, 10))
            }

            count("loan") shouldBe 0
            count("recurring_rule") shouldBe 0
            count("audit_entry") shouldBe entries
        }

    @Test
    fun `an audit append that fails after the loan was written rolls the loan back, and a retry works`() =
        runSuspending {
            val entries = count("audit_entry")
            audit.failRuleAudit = true

            shouldThrow<IllegalStateException> { schedules.create(june, schedule(), null, LocalDate.of(2026, 6, 10)) }

            count("loan") shouldBe 0
            count("recurring_rule") shouldBe 0
            count("audit_entry") shouldBe entries
            audit.failRuleAudit = false
            schedules.create(june, schedule(), null, LocalDate.of(2026, 6, 10))
            count("loan") shouldBe 1
            count("recurring_rule") shouldBe 1
        }

    @Test
    fun `an audit append that fails while the loan is closed leaves it open and its rule active`() =
        runSuspending {
            val loan = schedules.create(june, schedule(), null, LocalDate.of(2026, 6, 10))
            audit.failRuleAudit = true

            shouldThrow<IllegalStateException> { schedules.close(loan.meta.id, LocalDate.of(2026, 7, 20)) }

            kit.loanRepository.get(loan.meta.id)!!.closedOn shouldBe null
            kit.recurringRuleRepository
                .rulesOfLoan(loan.meta.id)
                .single()
                .status shouldBe RuleStatus.ACTIVE
            kit.trailOf("loan", loan.meta.id.value).map { it.action.name } shouldBe listOf("CREATE")
        }

    private fun count(table: String): Int =
        database.openHelper.writableDatabase.query("SELECT COUNT(*) FROM $table").use {
            it.moveToFirst()
            it.getInt(0)
        }

    /** Appends to the real log, except that a `recurring_rule` entry fails while [failRuleAudit] is set. */
    private class FailingRuleAudit(
        private val real: AuditLog,
    ) : AuditLog {
        @Volatile
        var failRuleAudit = false

        override suspend fun append(entry: AuditEntry) {
            if (failRuleAudit && entry.entityType == "recurring_rule") error("audit append failed")
            real.append(entry)
        }
    }
}
