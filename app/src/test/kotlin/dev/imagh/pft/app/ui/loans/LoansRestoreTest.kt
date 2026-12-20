package dev.imagh.pft.app.ui.loans

import dev.imagh.pft.app.data.QueryWorld
import dev.imagh.pft.app.data.audit.RoomAuditLog
import dev.imagh.pft.app.log.EntityAction
import dev.imagh.pft.app.log.SafeLog
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.app.testing.awaitSettled
import dev.imagh.pft.app.testing.closeWhenIdle
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.audit.AuditEntry
import dev.imagh.pft.ledger.audit.AuditLog
import dev.imagh.pft.ledger.loan.Loan
import dev.imagh.pft.ledger.loan.LoanDraft
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.loan.EmiSchedule
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.time.LocalDate

/**
 * The Undo of a loan deleted on its detail, which lives on the Loans list (slice F6c, plan FD11, FD13): the detail
 * pops with the id and [LoansViewModel.restore] brings the loan **and its schedule** back through
 * `LoanScheduleService`, over real in-memory Room. Today is 8 Dec 2026.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LoansRestoreTest {
    private val database = TestDatabase.create()
    private val audit = FailsOnDemand(RoomAuditLog(database.auditDao()))
    private val kit = RoomTestKit(database, auditLog = audit)
    private val world = QueryWorld(kit)
    private val today = LocalDate.of(2026, 12, 8)

    @Before
    fun start() {
        blocking {
            world.start()
            kit.categories.seedDefaults()
        }
        ShadowLog.clear()
    }

    @After
    fun closeDatabase() = database.closeWhenIdle()

    private fun <T> blocking(block: suspend () -> T): T = runBlocking { block() }

    /** The real audit log until a test sets [failure]; then every append throws it and Room rolls the write back. */
    private class FailsOnDemand(
        private val real: AuditLog,
    ) : AuditLog {
        var failure: Throwable? = null

        override suspend fun append(entry: AuditEntry) {
            failure?.let { throw it }
            real.append(entry)
        }
    }

    private fun viewModel() =
        LoansViewModel(kit.loanOverview, kit.loanSchedules).also { awaitMain { it.state.value.loaded } }

    private fun loan(schedule: EmiSchedule? = EmiSchedule(world.bank.meta.id, RuleMode.CONFIRM)): Loan =
        blocking {
            kit.loanSchedules.create(
                LoanDraft(
                    lender = "HDFC Bank",
                    name = "Home loan",
                    emiAmount = Paise(2_500_000),
                    firstEmiDate = LocalDate.of(2026, 10, 5),
                    tenureMonths = 12,
                ),
                schedule,
                null,
                today,
            )
        }

    private fun LoansViewModel.restoreAndWait(raw: String) {
        restore(raw)
        awaitMain { true }
        database.awaitSettled()
    }

    private fun logged() = ShadowLog.getLogs().filter { it.tag == SafeLog.TAG }.map { it.msg }

    @Test
    fun `restoring a deleted loan brings the loan and its schedule back and the list shows it`() {
        val loan = loan()
        val vm = viewModel()
        blocking { kit.loanSchedules.delete(loan.meta.id) }
        vm.reload()
        awaitMain {
            vm.state.value.lists.open
                .isEmpty()
        }

        vm.restore(loan.meta.id.value)
        awaitMain {
            vm.state.value.lists.open
                .isNotEmpty()
        }

        vm.state.value.lists.open
            .single()
            .loan.meta.id shouldBe loan.meta.id
        blocking { kit.loanSchedules.scheduleOf(loan.meta.id) }!!.meta.isDeleted shouldBe false
        blocking { kit.trailOf("loan", loan.meta.id.value) }.map { it.action } shouldBe
            listOf(AuditAction.CREATE, AuditAction.DELETE, AuditAction.RESTORE)
        blocking { kit.emiRules.ofLoan(loan.meta.id) }.map { it.meta.isDeleted } shouldBe listOf(false)
        vm.state.value.failedAction shouldBe null
        logged() shouldBe emptyList()
    }

    @Test
    fun `restoring a loan with no schedule brings it back alone`() {
        val loan = loan(schedule = null)
        val vm = viewModel()
        blocking { kit.loanSchedules.delete(loan.meta.id) }

        vm.restore(loan.meta.id.value)
        awaitMain {
            vm.state.value.lists.open
                .isNotEmpty()
        }

        blocking { kit.loanSchedules.scheduleOf(loan.meta.id) } shouldBe null
    }

    @Test
    fun `a blank id restores nothing and an unknown one is a stale Undo, not an error`() {
        val loan = loan()
        val vm = viewModel()
        blocking { kit.loanSchedules.delete(loan.meta.id) }

        vm.restoreAndWait("  ")
        vm.restoreAndWait("no-such-loan")

        blocking { kit.loanOverview.detail(loan.meta.id) } shouldBe null
        vm.state.value.failedAction shouldBe null
        logged() shouldBe emptyList()
    }

    @Test
    fun `restoring a loan that is not deleted writes nothing`() {
        val loan = loan()
        val vm = viewModel()

        vm.restoreAndWait(loan.meta.id.value)

        blocking { kit.trailOf("loan", loan.meta.id.value) }.map { it.action } shouldBe listOf(AuditAction.CREATE)
        vm.state.value.failedAction shouldBe null
    }

    @Test
    fun `a failing restore leaves the loan deleted, says so once and logs only enums`() {
        val loan = loan()
        val vm = viewModel()
        blocking { kit.loanSchedules.delete(loan.meta.id) }
        audit.failure = IllegalStateException("secret Home loan 25000")
        ShadowLog.clear()

        vm.restore(loan.meta.id.value)
        awaitMain { vm.state.value.failedAction != null }

        vm.state.value.failedAction shouldBe EntityAction.RESTORE
        blocking { kit.loanOverview.detail(loan.meta.id) } shouldBe null
        logged() shouldBe listOf("entity_action_failed kind=LOAN action=RESTORE")

        vm.failureShown()
        vm.state.value.failedAction shouldBe null
        audit.failure = null
        vm.restore(loan.meta.id.value)
        awaitMain {
            vm.state.value.lists.open
                .isNotEmpty()
        }
    }
}
