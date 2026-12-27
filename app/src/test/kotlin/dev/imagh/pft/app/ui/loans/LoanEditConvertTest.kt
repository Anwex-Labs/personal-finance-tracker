package dev.imagh.pft.app.ui.loans

import dev.imagh.pft.R
import dev.imagh.pft.app.data.QueryWorld.Companion.ist
import dev.imagh.pft.app.data.QueryWorld.Companion.rs
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.app.testing.awaitSettled
import dev.imagh.pft.ledger.account.AccountDraft
import dev.imagh.pft.ledger.account.AccountType
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.goal.GoalDraft
import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.ledger.loan.Loan
import dev.imagh.pft.ledger.transaction.Direction
import dev.imagh.pft.ledger.transaction.LedgerTransaction
import dev.imagh.pft.ledger.transaction.LineDraft
import dev.imagh.pft.ledger.transaction.TransactionDraft
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.TransferDraft
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.RuleMode
import io.kotest.assertions.withClue
import io.kotest.matchers.shouldBe
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

/**
 * [LoanEditViewModel] opened to convert a purchase (slice F7a, plan FD13): the route's `convert=<transactionId>` is
 * untrusted text, so it is read strictly and used only for a live, unlinked expense (anything else leaves the ordinary
 * empty form, with nothing converted); a valid one prefills the form; and Save writes the loan and marks the purchase
 * converted in one transaction, or neither. Today is 8 Dec 2026 (zone `Asia/Kolkata`).
 */
internal class LoanEditConvertTest : LoanEditViewModelTestBase() {
    private fun purchase(
        amount: Long = rs(49_999),
        at: Instant = ist(2026, 12, 3, 14, 0),
        account: AccountId = world.bank.meta.id,
        type: TransactionType = TransactionType.EXPENSE,
    ): LedgerTransaction =
        blocking {
            kit.transactions
                .create(
                    TransactionDraft(
                        type,
                        Paise(amount),
                        at,
                        account,
                        title = "Phone",
                        lines = listOf(LineDraft(null, Paise(amount), null)),
                    ),
                ).transaction
        }

    private fun stored(id: TransactionId): LedgerTransaction =
        checkNotNull(blocking { kit.transactionRepository.get(id) })

    private fun trail(id: TransactionId) = blocking { kit.trailOf("ledger_transaction", id.value) }.map { it.action }

    private fun auditRows(): Long =
        database.openHelper.readableDatabase.query("SELECT COUNT(*) FROM audit_entry").use { cursor ->
            cursor.moveToFirst()
            cursor.getLong(0)
        }

    // --- Prefill

    @Test
    fun `a purchase prefills the lender, principal, first EMI a month on and Pays from, and leaves the rest empty`() {
        val bought = purchase()

        val state = convertForm(bought.meta.id.value).state.value

        state.editing shouldBe false
        state.notFound shouldBe false
        state.lender.text shouldBe "HDFC"
        state.principal.text shouldBe "49,999.00"
        state.firstEmiOn shouldBe LocalDate.of(2027, 1, 3)
        state.accountId shouldBe world.bank.meta.id
        state.emiAmount.text shouldBe ""
        state.tenure.text shouldBe ""
        state.name.text shouldBe ""
        state.rate.text shouldBe ""
        state.fragment.text shouldBe ""
        state.emisPaid.text shouldBe "0"
        state.tracking shouldBe true
        state.mode shouldBe RuleMode.CONFIRM
    }

    @Test
    fun `the lender is the account's issuer when it has one, else the account's name`() {
        val issued =
            blocking {
                kit.accounts.create(AccountDraft("Salary account", AccountType.BANK, Paise(0), issuer = "Axis Bank"))
            }

        convertForm(purchase(account = issued.meta.id).meta.id.value)
            .state.value.lender.text shouldBe "Axis Bank"
        convertForm(purchase().meta.id.value)
            .state.value.lender.text shouldBe "HDFC"
    }

    @Test
    fun `the first EMI is a month on from the purchase day in the device zone, the day kept or clamped to month end`() {
        // 00:30 on 1 March in India is still 28 February in UTC: the zone decides the day.
        convertForm(purchase(at = ist(2026, 3, 1, 0, 30)).meta.id.value).state.value.firstEmiOn shouldBe
            LocalDate.of(2026, 4, 1)
        // 31 January has no 31 February: the EMI falls on the month's last day.
        convertForm(purchase(at = ist(2026, 1, 31, 12, 0)).meta.id.value).state.value.firstEmiOn shouldBe
            LocalDate.of(2026, 2, 28)
        convertForm(purchase(at = ist(2027, 12, 31, 12, 0)).meta.id.value).state.value.firstEmiOn shouldBe
            LocalDate.of(2028, 1, 31)
    }

    @Test
    fun `an archived account is still the lender but is not offered as Pays from`() {
        val bought = purchase()
        blocking { kit.accounts.archive(world.bank.meta.id) }

        val state = convertForm(bought.meta.id.value).state.value

        state.lender.text shouldBe "HDFC"
        state.accountId shouldBe null
    }

    // --- The argument is untrusted

    private fun assertOrdinaryForm(raw: String) =
        withClue("convert=$raw") {
            val state = convertForm(raw).state.value

            state.lender.text shouldBe ""
            state.principal.text shouldBe ""
            state.accountId shouldBe null
            state.firstEmiOn shouldBe today
            state.notFound shouldBe false
            state.loaded shouldBe true
        }

    @Test
    fun `an income, a transfer leg, a linked, converted or deleted purchase all open the ordinary form`() {
        val loan = existing(schedule = null)
        val income = purchase(type = TransactionType.INCOME)
        val moved =
            blocking {
                kit.transfers.create(
                    TransferDraft(
                        world.bank.meta.id,
                        world.savings.meta.id,
                        Paise(rs(100)),
                        ist(2026, 12, 3, 9),
                        "Move",
                    ),
                )
            }
        val emi = purchase()
        val converted = purchase()
        val gone = purchase()
        blocking {
            kit.loanLinks.linkEmi(emi.meta.id, loan.meta.id)
            kit.loanLinks.markConverted(converted.meta.id, loan.meta.id)
            kit.transactions.delete(gone.meta.id)
        }

        assertOrdinaryForm(income.meta.id.value)
        assertOrdinaryForm(moved.out.transaction.meta.id.value)
        assertOrdinaryForm(moved.into.transaction.meta.id.value)
        assertOrdinaryForm(emi.meta.id.value)
        assertOrdinaryForm(converted.meta.id.value)
        assertOrdinaryForm(gone.meta.id.value)
    }

    @Test
    fun `a purchase that counts towards a goal opens the ordinary form`() {
        val goal = blocking { kit.goals.create(GoalDraft("Car", Paise(rs(100_000)))) }
        val bought = purchase()
        blocking { kit.goalLinks.link(bought.meta.id, goal.meta.id) }

        assertOrdinaryForm(bought.meta.id.value)
    }

    @Test
    fun `a purchase added to a goal meanwhile writes neither the loan nor the conversion and says to remove it`() {
        val goal = blocking { kit.goals.create(GoalDraft("Car", Paise(rs(100_000)))) }
        val bought = purchase()
        val vm = convertForm(bought.meta.id.value)
        vm.onChange(LoanEditChange.EmiAmount("4,200"))
        blocking { kit.goalLinks.link(bought.meta.id, goal.meta.id) }
        val rows = auditRows()

        vm.submitAndSettle()

        loans() shouldBe emptyList()
        stored(bought.meta.id).neutralisedByLoanId shouldBe null
        auditRows() shouldBe rows
        vm.state.value.purchaseRefusal shouldBe R.string.error_goal_linked
        vm.state.value.saveFailed shouldBe false
        vm.state.value.saving shouldBe false
        vm.state.value.saved shouldBe false
        logged() shouldBe emptyList()
    }

    @Test
    fun `blank, garbage, hostile, oversized and unknown ids open the ordinary form and read nothing`() {
        val bought = purchase()
        val line =
            blocking { kit.transactionLineRepository.liveLinesOf(bought.meta.id) }
                .single()
                .meta.id.value

        listOf(
            "",
            "   ",
            "not-an-id",
            "'; DROP TABLE ledger_transaction; --",
            bought.meta.id.value
                .uppercase(),
            " ${bought.meta.id.value}",
            "${bought.meta.id.value} ",
            bought.meta.id.value + "0",
            "a".repeat(10_000),
            "01a1968d-3900-7000-8000-000000000000",
            line,
        ).forEach { assertOrdinaryForm(it) }
    }

    @Test
    fun `an ordinary form opened from a refused purchase saves a loan and converts nothing`() {
        val loan = existing(schedule = null)
        val linked = purchase()
        blocking { kit.loanLinks.linkEmi(linked.meta.id, loan.meta.id) }
        val trailBefore = trail(linked.meta.id)
        val vm = convertForm(linked.meta.id.value)
        vm.fill()

        vm.saveAndWait()

        loans().size shouldBe 2
        stored(linked.meta.id).loanId shouldBe loan.meta.id
        stored(linked.meta.id).neutralisedByLoanId shouldBe null
        trail(linked.meta.id) shouldBe trailBefore
    }

    @Test
    fun `an existing loan's edit ignores the argument and never converts`() {
        val loan = existing(schedule = null)
        val bought = purchase()

        val vm = open(loan.meta.id.value, convert = bought.meta.id.value)

        vm.state.value.editing shouldBe true
        vm.state.value.lender.text shouldBe "HDFC Bank"
        vm.state.value.principal.text shouldBe "30,00,000.00"
        vm.saveAndWait()
        stored(bought.meta.id).neutralisedByLoanId shouldBe null
    }

    // --- Saving

    @Test
    fun `saving writes the loan, its schedule and the conversion, one audit trail each`() {
        val bought = purchase()
        val vm = convertForm(bought.meta.id.value)
        vm.onChange(LoanEditChange.EmiAmount("4,200"))
        vm.onChange(LoanEditChange.Tenure("12"))

        vm.saveAndWait()

        val loan: Loan = loans().single()
        loan.lender shouldBe "HDFC"
        loan.principal shouldBe Paise(rs(49_999))
        loan.emiAmount shouldBe Paise(rs(4_200))
        loan.firstEmiDate shouldBe LocalDate.of(2027, 1, 3)
        loan.emisBeforeTracking shouldBe 0
        stored(bought.meta.id).neutralisedByLoanId shouldBe loan.meta.id
        stored(bought.meta.id).loanId shouldBe null
        checkNotNull(ruleOf(loan)).accountId shouldBe world.bank.meta.id
        loanTrail(loan) shouldBe listOf(AuditAction.CREATE)
        ruleTrail(checkNotNull(ruleOf(loan))) shouldBe listOf(AuditAction.CREATE)
        trail(bought.meta.id) shouldBe listOf(AuditAction.CREATE, AuditAction.UPDATE)
        blocking { kit.trailOf("ledger_transaction", bought.meta.id.value) }
            .last()
            .changes.keys shouldBe setOf("neutralised_by_loan_id")
        logged() shouldBe emptyList()
    }

    @Test
    fun `with tracking off the loan is still saved with the conversion and no schedule`() {
        val bought = purchase()
        val vm = convertForm(bought.meta.id.value)
        vm.onChange(LoanEditChange.EmiAmount("4,200"))
        vm.onChange(LoanEditChange.Track(false))

        vm.saveAndWait()

        val loan = loans().single()
        ruleOf(loan) shouldBe null
        stored(bought.meta.id).neutralisedByLoanId shouldBe loan.meta.id
    }

    @Test
    fun `a purchase linked meanwhile writes neither the loan nor the conversion and says to unlink it`() {
        val other = existing(schedule = null)
        val bought = purchase()
        val vm = convertForm(bought.meta.id.value)
        vm.onChange(LoanEditChange.EmiAmount("4,200"))
        blocking { kit.loanLinks.linkEmi(bought.meta.id, other.meta.id) }
        val rows = auditRows()

        vm.submitAndSettle()

        loans() shouldBe listOf(other)
        stored(bought.meta.id).neutralisedByLoanId shouldBe null
        auditRows() shouldBe rows
        vm.state.value.purchaseRefusal shouldBe R.string.error_loan_linked
        vm.state.value.saveFailed shouldBe false
        vm.state.value.saving shouldBe false
        vm.state.value.saved shouldBe false
        logged() shouldBe emptyList()

        // Unlinked meanwhile, the same form saves, and the old refusal is gone.
        blocking { kit.loanLinks.unlink(bought.meta.id) }
        vm.saveAndWait()

        vm.state.value.purchaseRefusal shouldBe null
        stored(bought.meta.id).neutralisedByLoanId shouldBe loans().single { it != other }.meta.id
    }

    @Test
    fun `a purchase turned into an income meanwhile writes nothing and says only an expense can be linked`() {
        val bought = purchase()
        val vm = convertForm(bought.meta.id.value)
        vm.onChange(LoanEditChange.EmiAmount("4,200"))
        blocking {
            kit.writer.update(kit.transactionRepository, bought.meta.id) {
                it.copy(type = TransactionType.INCOME, direction = Direction.IN)
            }
        }
        val rows = auditRows()

        vm.submitAndSettle()

        loans() shouldBe emptyList()
        auditRows() shouldBe rows
        vm.state.value.purchaseRefusal shouldBe R.string.error_not_linkable
        logged() shouldBe emptyList()
    }

    @Test
    fun `a purchase deleted meanwhile writes nothing and ends in not found, with nothing logged`() {
        val bought = purchase()
        val vm = convertForm(bought.meta.id.value)
        vm.onChange(LoanEditChange.EmiAmount("4,200"))
        blocking { kit.transactions.delete(bought.meta.id) }
        val rows = auditRows()

        vm.submitAndSettle()
        awaitMain { vm.state.value.notFound }

        loans() shouldBe emptyList()
        auditRows() shouldBe rows
        logged() shouldBe emptyList()
    }

    @Test
    fun `an audit failure after the loan was written rolls the whole save back and a retry converts once`() {
        val bought = purchase()
        val vm = convertForm(bought.meta.id.value)
        vm.onChange(LoanEditChange.EmiAmount("4,200"))
        vm.onChange(LoanEditChange.Track(false))
        audit.failure = IllegalStateException("disk full")
        val rows = auditRows()

        vm.submitAndSettle()

        loans() shouldBe emptyList()
        stored(bought.meta.id).neutralisedByLoanId shouldBe null
        auditRows() shouldBe rows
        vm.state.value.saveFailed shouldBe true

        audit.failure = null
        vm.saveAndWait()
        database.awaitSettled()

        stored(bought.meta.id).neutralisedByLoanId shouldBe loans().single().meta.id
        trail(bought.meta.id) shouldBe listOf(AuditAction.CREATE, AuditAction.UPDATE)
    }
}
