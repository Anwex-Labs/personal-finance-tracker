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
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.ledger.loan.Loan
import dev.imagh.pft.ledger.loan.LoanDraft
import dev.imagh.pft.ledger.transaction.Direction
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
 * [TransactionDetailViewModel]'s loan side (slice F7a, plan FD5, FD13) over real in-memory Room: the "Loan" fact and
 * the loan actions a transaction offers, the picker's open loans, and Link, Convert and Unlink through `LoanLinks`
 * (what they write and audit, what a stale screen is told, and what a failure logs). "Now" is 2026-11-15 10:00 in
 * `Asia/Kolkata`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TransactionDetailLoanTest {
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

    private fun loan(
        name: String?,
        lender: String = "HDFC Bank",
    ): Loan =
        h.blocking {
            h.kit.loans.create(
                LoanDraft(lender, name, emiAmount = Paise(rs(2_500)), firstEmiDate = LocalDate.of(2026, 12, 5)),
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

    private fun trail(id: String) = h.blocking { h.kit.trailOf("ledger_transaction", id) }

    private fun stored(id: String) = checkNotNull(h.blocking { h.kit.transactionRepository.get(TransactionId(id)) })

    private fun logLines() = ShadowLog.getLogs().filter { it.tag == SafeLog.TAG }.map { it.msg }

    // --- What the detail offers

    @Test
    fun `an unlinked expense offers Link and Convert and no Loan fact, and lists the open loans by name`() {
        val zed = loan("Zed car")
        val home = loan("Home loan")
        val closed = loan("Old loan")
        val gone = loan("Gone loan")
        val byLender = loan(null, lender = "Axis Bank")
        h.blocking {
            h.kit.loans.close(closed.meta.id, LocalDate.of(2026, 11, 1))
            h.kit.loans.delete(gone.meta.id)
        }

        val state = open(expense()).state.value

        state.detail!!.loanActions shouldBe listOf(EntityAction.LINK_LOAN, EntityAction.CONVERT)
        state.loanFact shouldBe null
        // Open and live only, in the loan list's order (name ignoring case), a loan with no name by its lender.
        state.loanChoices shouldBe
            listOf(
                LoanChoice(byLender.meta.id.value, "Axis Bank"),
                LoanChoice(home.meta.id.value, "Home loan"),
                LoanChoice(zed.meta.id.value, "Zed car"),
            )
    }

    @Test
    fun `an income and both legs of a transfer offer no loan action, no fact and no choices`() {
        loan("Home loan")
        val income = expense(TransactionType.INCOME)
        val moved =
            h.blocking {
                h.kit.transfers.create(
                    TransferDraft(
                        world.bank.meta.id,
                        world.savings.meta.id,
                        Paise(rs(100)),
                        ist(2026, 11, 14, 9),
                        "Move",
                    ),
                )
            }

        listOf(income, moved.out.transaction.meta.id.value, moved.into.transaction.meta.id.value).forEach { id ->
            val state = open(id).state.value

            state.detail!!.loanActions shouldBe emptyList()
            state.loanFact shouldBe null
            state.loanChoices shouldBe emptyList()
        }
    }

    @Test
    fun `an EMI of a loan reads EMI with the loan's name, offers only Unlink and needs no choices`() {
        val home = loan("Home loan")
        val id = expense()
        h.blocking { h.kit.loanLinks.linkEmi(TransactionId(id), home.meta.id) }

        val state = open(id).state.value

        state.loanFact shouldBe LoanFact(home.meta.id.value, "Home loan", converted = false)
        state.loanFact!!.tappable shouldBe true
        state.detail!!.loanActions shouldBe listOf(EntityAction.UNLINK_LOAN)
        state.loanChoices shouldBe emptyList()
    }

    @Test
    fun `a purchase converted into a loan reads as converted, and a closed loan is still named and tappable`() {
        val phone = loan("iPhone EMI")
        val id = expense()
        h.blocking {
            h.kit.loanLinks.markConverted(TransactionId(id), phone.meta.id)
            h.kit.loans.close(phone.meta.id, LocalDate.of(2026, 11, 1))
        }

        val state = open(id).state.value

        state.loanFact shouldBe LoanFact(phone.meta.id.value, "iPhone EMI", converted = true)
        state.loanFact!!.tappable shouldBe true
        state.detail!!.loanActions shouldBe listOf(EntityAction.UNLINK_LOAN)
    }

    @Test
    fun `a loan with no name of its own is named by its lender`() {
        val unnamed = loan(null, lender = "Axis Bank")
        val id = expense()
        h.blocking { h.kit.loanLinks.linkEmi(TransactionId(id), unnamed.meta.id) }

        open(id)
            .state.value.loanFact!!
            .name shouldBe "Axis Bank"
    }

    @Test
    fun `a link to a deleted loan has no name and is not tappable, carries the loan id and still offers Unlink`() {
        val home = loan("Home loan")
        val id = expense()
        h.blocking {
            h.kit.loanLinks.linkEmi(TransactionId(id), home.meta.id)
            h.kit.loans.delete(home.meta.id)
        }

        val state = open(id).state.value

        state.loanFact shouldBe LoanFact(home.meta.id.value, null, converted = false)
        state.loanFact!!.tappable shouldBe false
        state.detail!!.loanActions shouldBe listOf(EntityAction.UNLINK_LOAN)
    }

    // --- Link, Convert, Unlink

    @Test
    fun `linking an expense writes its loan id, audits one manual update and shows the fact`() {
        val home = loan("Home loan")
        val id = expense()
        val vm = open(id)
        ShadowLog.clear()

        vm.link(DetailLink.Loan(LoanPick.Link, home.meta.id.value))
        awaitMain { vm.state.value.loanFact != null }

        stored(id).loanId shouldBe home.meta.id
        stored(id).neutralisedByLoanId shouldBe null
        val last = trail(id).last()
        last.action shouldBe AuditAction.UPDATE
        last.changes.keys shouldBe setOf("loan_id")
        last.changes.getValue("loan_id").new shouldBe home.meta.id.value
        vm.state.value.loanFact shouldBe LoanFact(home.meta.id.value, "Home loan", converted = false)
        vm.state.value.detail!!
            .loanActions shouldBe listOf(EntityAction.UNLINK_LOAN)
        vm.state.value.busy shouldBe false
        logLines() shouldBe emptyList()
        // The new row shows in the history, naming the loan.
        vm.state.value.history!!
            .names.loans shouldBe mapOf(home.meta.id.value to "Home loan")
    }

    @Test
    fun `converting a purchase writes its converted-into loan id and audits one update`() {
        val phone = loan("iPhone EMI")
        val id = expense()
        val vm = open(id)

        vm.link(DetailLink.Loan(LoanPick.Convert, phone.meta.id.value))
        awaitMain { vm.state.value.loanFact != null }

        stored(id).neutralisedByLoanId shouldBe phone.meta.id
        stored(id).loanId shouldBe null
        trail(id).last().changes.keys shouldBe setOf("neutralised_by_loan_id")
        vm.state.value.loanFact shouldBe LoanFact(phone.meta.id.value, "iPhone EMI", converted = true)
        vm.state.value.detail!!
            .loanActions shouldBe listOf(EntityAction.UNLINK_LOAN)
    }

    @Test
    fun `unlinking clears an EMI link and a conversion, each audited, and the actions come back`() {
        val home = loan("Home loan")
        val emi = expense()
        val purchase = expense()
        h.blocking {
            h.kit.loanLinks.linkEmi(TransactionId(emi), home.meta.id)
            h.kit.loanLinks.markConverted(TransactionId(purchase), home.meta.id)
        }

        listOf(emi to "loan_id", purchase to "neutralised_by_loan_id").forEach { (id, column) ->
            val vm = open(id)

            vm.unlink(LinkKind.LOAN)
            awaitMain { vm.state.value.loanFact == null }

            stored(id).loanId shouldBe null
            stored(id).neutralisedByLoanId shouldBe null
            trail(id).last().changes.keys shouldBe setOf(column)
            vm.state.value.detail!!
                .loanActions shouldBe listOf(EntityAction.LINK_LOAN, EntityAction.CONVERT)
        }
    }

    @Test
    fun `unlinking a link to a deleted loan works`() {
        val home = loan("Home loan")
        val id = expense()
        h.blocking {
            h.kit.loanLinks.linkEmi(TransactionId(id), home.meta.id)
            h.kit.loans.delete(home.meta.id)
        }
        val vm = open(id)

        vm.unlink(LinkKind.LOAN)
        awaitMain { vm.state.value.loanFact == null }

        stored(id).loanId shouldBe null
        vm.state.value.failedAction shouldBe null
    }

    @Test
    fun `an action the transaction does not offer is ignored, so nothing is written, refused or shown`() {
        val home = loan("Home loan")
        val linked = expense()
        val plain = expense()
        val income = expense(TransactionType.INCOME)
        h.blocking { h.kit.loanLinks.linkEmi(TransactionId(linked), home.meta.id) }
        val before = h.auditRows()
        val loanId = home.meta.id.value

        // Link and Convert are offered to an unlinked expense only (Unlink of an unlinked one is core's no-op).
        // Were one not ignored, core would refuse it (LoanLinked, NotLinkable) and the screen would show that.
        val ignored =
            listOf(
                open(linked).also { it.link(DetailLink.Loan(LoanPick.Link, loanId)) },
                open(linked).also { it.link(DetailLink.Loan(LoanPick.Convert, loanId)) },
                open(income).also { it.link(DetailLink.Loan(LoanPick.Link, loanId)) },
                open(income).also { it.link(DetailLink.Loan(LoanPick.Convert, loanId)) },
                open(plain).also { it.unlink(LinkKind.LOAN) },
            )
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
    fun `a loan deleted since the picker was read is said to be gone, nothing is written or logged`() {
        val home = loan("Home loan")
        val id = expense()
        val vm = open(id)
        h.blocking { h.kit.loans.delete(home.meta.id) }
        val before = h.auditRows()
        ShadowLog.clear()

        vm.link(DetailLink.Loan(LoanPick.Link, home.meta.id.value))
        // The refusal is shown at once and the screen then reads again, which drops the deleted loan from the picker.
        awaitMain {
            vm.state.value.refusal != null &&
                vm.state.value.loanChoices
                    .isEmpty()
        }

        vm.state.value.refusal shouldBe R.string.transaction_loan_gone
        vm.state.value.notFound shouldBe false
        vm.state.value.failedAction shouldBe null
        vm.state.value.busy shouldBe false
        vm.state.value.loanChoices shouldBe emptyList()
        h.auditRows() shouldBe before
        logLines() shouldBe emptyList()
    }

    @Test
    fun `a loan id that is not a stored loan is refused the same way`() {
        val id = expense()
        val vm = open(id)

        vm.link(DetailLink.Loan(LoanPick.Convert, "not-a-loan"))
        awaitMain { vm.state.value.refusal != null }

        vm.state.value.refusal shouldBe R.string.transaction_loan_gone
        stored(id).neutralisedByLoanId shouldBe null
        logLines() shouldBe emptyList()
    }

    @Test
    fun `a purchase converted meanwhile is told to be unlinked first, and an income made meanwhile is not linkable`() {
        val home = loan("Home loan")
        val converted = expense()
        val turnedIncome = expense()
        val staleConverted = open(converted)
        val staleIncome = open(turnedIncome)
        h.blocking {
            h.kit.loanLinks.markConverted(TransactionId(converted), home.meta.id)
            h.kit.writer.update(h.kit.transactionRepository, TransactionId(turnedIncome)) {
                it.copy(type = TransactionType.INCOME, direction = Direction.IN)
            }
        }
        ShadowLog.clear()

        staleConverted.link(DetailLink.Loan(LoanPick.Link, home.meta.id.value))
        staleIncome.link(DetailLink.Loan(LoanPick.Link, home.meta.id.value))
        awaitMain { staleConverted.state.value.refusal != null && staleIncome.state.value.refusal != null }

        staleConverted.state.value.refusal shouldBe R.string.error_loan_linked
        staleIncome.state.value.refusal shouldBe R.string.error_not_linkable
        stored(converted).loanId shouldBe null
        stored(turnedIncome).loanId shouldBe null
        logLines() shouldBe emptyList()

        staleConverted.failureShown()
        staleConverted.state.value.refusal shouldBe null
    }

    @Test
    fun `a transaction deleted meanwhile ends in not found, not in a failure`() {
        val home = loan("Home loan")
        val id = expense()
        val vm = open(id)
        h.blocking { h.kit.transactions.delete(TransactionId(id)) }
        ShadowLog.clear()

        vm.link(DetailLink.Loan(LoanPick.Link, home.meta.id.value))
        awaitMain { vm.state.value.notFound }

        vm.state.value.failedAction shouldBe null
        vm.state.value.refusal shouldBe null
        logLines() shouldBe emptyList()
    }

    @Test
    fun `an unexpected failure writes nothing, shows the fixed failure for that action and logs only the enums`() {
        val home = loan("Home loan")
        val plain = expense()
        val linked = expense()
        h.blocking { h.kit.loanLinks.linkEmi(TransactionId(linked), home.meta.id) }
        val plainVm = open(plain)
        val linkedVm = open(linked)
        h.failure = IllegalStateException("disk full: Home loan 25,000")
        val before = h.auditRows()
        ShadowLog.clear()

        plainVm.link(DetailLink.Loan(LoanPick.Link, home.meta.id.value))
        awaitMain { plainVm.state.value.failedAction == EntityAction.LINK_LOAN }
        plainVm.link(DetailLink.Loan(LoanPick.Convert, home.meta.id.value))
        awaitMain { plainVm.state.value.failedAction == EntityAction.CONVERT }
        linkedVm.unlink(LinkKind.LOAN)
        awaitMain { linkedVm.state.value.failedAction == EntityAction.UNLINK_LOAN }

        stored(plain).loanId shouldBe null
        stored(plain).neutralisedByLoanId shouldBe null
        stored(linked).loanId shouldBe home.meta.id
        h.auditRows() shouldBe before
        plainVm.state.value.busy shouldBe false
        logLines() shouldBe
            listOf(
                "entity_action_failed kind=TRANSACTION action=LINK_LOAN",
                "entity_action_failed kind=TRANSACTION action=CONVERT",
                "entity_action_failed kind=TRANSACTION action=UNLINK_LOAN",
            )
    }

    @Test
    fun `a link is never moved, because with one in place only Unlink is offered`() {
        val home = loan("Home loan")
        val car = loan("Car loan")
        val id = expense()
        val vm = open(id)
        vm.link(DetailLink.Loan(LoanPick.Link, home.meta.id.value))
        awaitMain { vm.state.value.loanFact != null }
        val updates = trail(id).count { it.action == AuditAction.UPDATE }

        vm.link(DetailLink.Loan(LoanPick.Link, car.meta.id.value))
        awaitMain { true }
        h.database.awaitSettled()

        stored(id).loanId shouldBe home.meta.id
        trail(id).count { it.action == AuditAction.UPDATE } shouldBe updates
    }
}
