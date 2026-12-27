package dev.imagh.pft.app.ui.transactions

import android.os.Looper
import dev.imagh.pft.app.data.QueryWorld.Companion.ist
import dev.imagh.pft.app.data.QueryWorld.Companion.rs
import dev.imagh.pft.app.log.EntityAction
import dev.imagh.pft.app.log.SafeLog
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.ledger.transaction.LineDraft
import dev.imagh.pft.ledger.transaction.TransactionDraft
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.TransactionWithLines
import dev.imagh.pft.ledger.transaction.TransferDraft
import dev.imagh.pft.ledger.transaction.TxnSource
import dev.imagh.pft.ledger.transaction.TxnState
import dev.imagh.pft.money.Paise
import io.kotest.matchers.shouldBe
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog

/**
 * [TransactionDetailViewModel] over real in-memory Room through the production wiring (slice C C5a): what it reads
 * (an expense with its items, a transfer from either leg), what it refuses to open (an id that is blank, unknown,
 * deleted or not a transaction), Delete (both legs of a transfer), Mark verified (audited, offered only when
 * unverified) and what a failure does. "Now" is 2026-11-15 10:00 in `Asia/Kolkata`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TransactionDetailViewModelTest {
    private val h = EditHarness()
    private val world get() = h.world

    @Before
    fun start() {
        h.start()
        ShadowLog.clear()
    }

    @After
    fun close() = h.close()

    /** How many times a read looked up the names: one per read of a transaction that exists. */
    private var reads = 0

    private fun open(
        raw: String?,
        wait: Boolean = true,
    ): TransactionDetailViewModel {
        val store =
            DetailStore(
                h.kit.transactions,
                h.kit.transfers,
                h.kit.runner,
                {
                    reads++
                    NameLookups.read(h.kit.accounts, h.kit.categories, h.kit.tags)
                },
                HistorySource(h.kit.auditQueries, h.kit.identity, h.kit.recordNames, h.kit.budgetNames),
                DetailLinks(
                    DetailLoans(h.kit.loanLinks, h.kit.loans, h.kit.loanOverview),
                    DetailGoals(h.kit.goalLinks, h.kit.goals, h.kit.goalOverview),
                ),
            )
        val vm = TransactionDetailViewModel(store, { h.now }, raw)
        if (wait) awaitMain { vm.state.value.loaded }
        return vm
    }

    private fun expense(): TransactionWithLines =
        h.blocking {
            h.kit.transactions.create(
                TransactionDraft(
                    TransactionType.EXPENSE,
                    Paise(rs(500)),
                    ist(2026, 11, 14, 9),
                    world.bank.meta.id,
                    title = "Shopping",
                    lines = listOf(world.item(rs(300), world.groceries, world.trip), world.item(rs(200), world.dining)),
                ),
            )
        }

    private fun transfer() =
        h.blocking {
            h.kit.transfers.create(
                TransferDraft(world.bank.meta.id, world.savings.meta.id, Paise(rs(100)), ist(2026, 11, 14, 9), "Move"),
            )
        }

    /** Makes the stored transaction [id] unverified and captured from an SMS, the way M1b will write it. */
    private fun markUnverified(id: String) =
        h.blocking {
            h.kit.writer.update(h.kit.transactionRepository, TransactionId(id)) {
                it.copy(state = TxnState.UNVERIFIED, source = TxnSource.SMS)
            }
        }

    private fun stored(id: String) = h.blocking { h.kit.transactionRepository.get(TransactionId(id)) }

    private fun trail(id: String) = h.blocking { h.kit.trailOf("ledger_transaction", id) }

    /** What this app logged (the framework writes its own lines, which are not ours to judge). */
    private fun logLines() = ShadowLog.getLogs().filter { it.tag == SafeLog.TAG }.map { it.msg }

    // --- Reading

    @Test
    fun `an expense opens with its items, the names its facts use and its history`() {
        val saved = expense()

        val state = open(saved.transaction.meta.id.value).state.value

        state.notFound shouldBe false
        state.detail!!.transaction.title shouldBe "Shopping"
        state.detail!!.lines.map { it.amount.value } shouldBe listOf(rs(300), rs(200))
        state.detail!!.into shouldBe null
        state.names.accounts[world.bank.meta.id] shouldBe "HDFC"
        state.history!!
            .entries
            .map { it.entityType }
            .toSet() shouldBe setOf("ledger_transaction", "transaction_line")
        state.history!!
            .names.users.values
            .toList() shouldBe listOf("Akash")
        state.history!!
            .names.devices.values
            .toList() shouldBe listOf("Pixel")
        state.zone shouldBe h.now.zone
    }

    @Test
    fun `a transfer opens from either leg's id and shows both legs`() {
        val moved = transfer()
        val outId = moved.out.transaction.meta.id.value
        val inId = moved.into.transaction.meta.id.value

        val fromOut = open(outId).state.value.detail!!
        val fromIn = open(inId).state.value.detail!!

        fromOut.transaction.meta.id.value shouldBe outId
        fromOut.into!!
            .meta.id.value shouldBe inId
        fromIn.transaction.meta.id.value shouldBe outId
        fromIn.into!!
            .meta.id.value shouldBe inId
        fromOut.lines.size shouldBe 1
        // The history is the outgoing leg's rows, with only the incoming leg's own row besides: its item repeats.
        val history = open(inId).state.value.history!!
        history.incoming shouldBe inId
        history.entries.count { it.entityType == "transaction_line" } shouldBe 1
        history.entries.count { it.entityType == "ledger_transaction" } shouldBe 2
    }

    @Test
    fun `an id that is missing, blank, unknown, or deleted ends in not found with nothing drawn`() {
        val gone = expense()
        h.blocking { h.kit.transactions.delete(gone.transaction.meta.id) }

        listOf(null, "", "   ", "no-such-id", gone.transaction.meta.id.value).forEach { raw ->
            val state = open(raw).state.value
            state.notFound shouldBe true
            state.detail shouldBe null
        }
    }

    @Test
    fun `a stored transaction with no live item is not shown, because core never writes one`() {
        h.blocking { world.row("t-corrupt", ist(2026, 11, 14, 9)) }

        open("t-corrupt").state.value.notFound shouldBe true
    }

    @Test
    fun `the id of an item is not a transaction`() {
        val saved = expense()

        open(
            saved.lines
                .first()
                .meta.id.value,
        ).state.value.notFound shouldBe true
    }

    @Test
    fun `a deleted category, tag and account still read by name in the history`() {
        val saved = expense()
        h.blocking {
            h.kit.transactions.edit(
                saved.transaction.meta.id,
                TransactionDraft(
                    TransactionType.EXPENSE,
                    Paise(rs(500)),
                    ist(2026, 11, 14, 9),
                    world.savings.meta.id,
                    title = "Shopping",
                    lines =
                        saved.lines.mapIndexed { index, line ->
                            LineDraft(
                                line.meta.id,
                                line.amount,
                                world.travel.meta.id
                                    .takeIf { index == 0 },
                            )
                        },
                ),
            )
            h.kit.transactions.delete(saved.transaction.meta.id)
            h.kit.accounts.delete(world.bank.meta.id)
            h.kit.categories.delete(world.groceries.meta.id)
            h.kit.tags.delete(world.trip.meta.id)
            h.kit.transactions.restore(saved.transaction.meta.id)
        }

        val names =
            open(saved.transaction.meta.id.value)
                .state.value.history!!
                .names

        names.categories[world.groceries.meta.id.value] shouldBe "Groceries"
        names.tags[world.trip.meta.id.value] shouldBe "Trip"
        names.accounts[world.bank.meta.id.value] shouldBe "HDFC"
    }

    @Test
    fun `a budget the transaction is in reads by name in the facts and history, archived or deleted too`() {
        val saved = expense()
        val goa = h.manualBudget("Goa trip")
        val wedding = h.manualBudget("Wedding")
        val old = h.manualBudget("Old")
        h.blocking {
            val ids = setOf(goa.meta.id, wedding.meta.id, old.meta.id)
            h.kit.transactions.edit(saved.transaction.meta.id, draftOf(saved, ids))
            h.kit.budgets.archive(wedding.meta.id)
            h.kit.budgets.delete(old.meta.id)
        }

        val state = open(saved.transaction.meta.id.value).state.value

        state.detail!!.transaction.budgetIds shouldBe setOf(goa.meta.id, wedding.meta.id, old.meta.id)
        state.names.budgets shouldBe
            mapOf(goa.meta.id to "Goa trip", wedding.meta.id to "Wedding", old.meta.id to "Old")
        state.history!!.names.budgets shouldBe
            mapOf(goa.meta.id.value to "Goa trip", wedding.meta.id.value to "Wedding", old.meta.id.value to "Old")
    }

    @Test
    fun `a transaction with no budget reads no budget name`() {
        val saved = expense()

        val state = open(saved.transaction.meta.id.value).state.value

        state.names.budgets shouldBe emptyMap()
        state.history!!.names.budgets shouldBe emptyMap()
    }

    /** The stored [saved] expense as a draft that changes only its budgets to [ids]. */
    private fun draftOf(
        saved: TransactionWithLines,
        ids: Set<BudgetId>,
    ) = TransactionDraft(
        TransactionType.EXPENSE,
        saved.transaction.amount,
        saved.transaction.occurredAt,
        saved.transaction.accountId,
        title = saved.transaction.title,
        lines = saved.lines.map { LineDraft(it.meta.id, it.amount, it.categoryId, it.tagIds) },
        budgetIds = ids,
    )

    // --- Delete

    @Test
    fun `delete tombstones the transaction, audits it and pops with its id`() {
        val saved = expense()
        val id = saved.transaction.meta.id.value
        val vm = open(id)

        vm.delete()
        awaitMain { vm.state.value.deleted != null }

        vm.state.value.deleted shouldBe id
        stored(id)!!.meta.isDeleted shouldBe true
        trail(id).map { it.action } shouldBe listOf(AuditAction.CREATE, AuditAction.DELETE)
        logLines() shouldBe emptyList()
    }

    @Test
    fun `deleting a transfer deletes both legs and pops with the outgoing leg's id`() {
        val moved = transfer()
        val outId = moved.out.transaction.meta.id.value
        val inId = moved.into.transaction.meta.id.value
        val vm = open(inId)

        vm.delete()
        awaitMain { vm.state.value.deleted != null }

        vm.state.value.deleted shouldBe outId
        stored(outId)!!.meta.isDeleted shouldBe true
        stored(inId)!!.meta.isDeleted shouldBe true
    }

    @Test
    fun `deleting what another path already deleted still pops with its id`() {
        val saved = expense()
        val id = saved.transaction.meta.id.value
        val vm = open(id)
        h.blocking { h.kit.transactions.delete(saved.transaction.meta.id) }

        vm.delete()
        awaitMain { vm.state.value.deleted != null }

        vm.state.value.deleted shouldBe id
        vm.state.value.notFound shouldBe false
        trail(id).map { it.action } shouldBe listOf(AuditAction.CREATE, AuditAction.DELETE)
    }

    @Test
    fun `a failing delete writes nothing, shows the fixed failure and logs only the kind and the action`() {
        val saved = expense()
        val id = saved.transaction.meta.id.value
        val vm = open(id)
        h.failure = IllegalStateException("disk full: Shopping")
        ShadowLog.clear()
        val before = h.auditRows()

        vm.delete()
        awaitMain { vm.state.value.failedAction != null }

        vm.state.value.failedAction shouldBe EntityAction.DELETE
        vm.state.value.deleted shouldBe null
        vm.state.value.busy shouldBe false
        stored(id)!!.meta.isDeleted shouldBe false
        h.auditRows() shouldBe before
        logLines() shouldBe listOf("entity_action_failed kind=TRANSACTION action=DELETE")

        vm.failureShown()
        vm.state.value.failedAction shouldBe null
    }

    @Test
    fun `after a delete the screen is leaving, so a verify does nothing and shows no not-found`() {
        val saved = expense()
        val id = saved.transaction.meta.id.value
        markUnverified(id)
        val vm = open(id)
        vm.delete()
        awaitMain { vm.state.value.deleted != null }

        vm.verify()
        // A verify that was wrongly launched marks the screen busy at once and ends in not-found.
        awaitMain { !vm.state.value.busy }

        vm.state.value.notFound shouldBe false
        vm.state.value.failedAction shouldBe null
        stored(id)!!.state shouldBe TxnState.UNVERIFIED
    }

    // --- Mark verified

    @Test
    fun `an unverified transaction offers Mark verified, and verifying it is audited with who did it`() {
        val saved = expense()
        val id = saved.transaction.meta.id.value
        markUnverified(id)
        val vm = open(id)
        vm.state.value.detail!!
            .canVerify shouldBe true

        vm.verify()
        awaitMain {
            vm.state.value.detail
                ?.transaction
                ?.state == TxnState.VERIFIED
        }

        stored(id)!!.state shouldBe TxnState.VERIFIED
        vm.state.value.detail!!
            .canVerify shouldBe false
        val last = trail(id).last()
        last.action shouldBe AuditAction.UPDATE
        last.changes.keys shouldBe setOf("state")
        last.changes.getValue("state").old shouldBe "UNVERIFIED"
        last.changes.getValue("state").new shouldBe "VERIFIED"
        // The new row shows in the history without leaving the screen.
        vm.state.value.history!!
            .entries
            .filter { it.entityId == id && it.action == AuditAction.UPDATE }
            .map { it.changes.keys } shouldBe listOf(setOf("state", "source"), setOf("state"))
    }

    @Test
    fun `a verified transaction does not offer Mark verified`() {
        val saved = expense()

        open(saved.transaction.meta.id.value)
            .state.value.detail!!
            .canVerify shouldBe false
    }

    @Test
    fun `verifying what another path deleted meanwhile ends in not found, not in a failure`() {
        val saved = expense()
        val id = saved.transaction.meta.id.value
        markUnverified(id)
        val vm = open(id)
        h.blocking { h.kit.transactions.delete(saved.transaction.meta.id) }
        ShadowLog.clear()

        vm.verify()
        awaitMain { vm.state.value.notFound }

        vm.state.value.failedAction shouldBe null
        logLines() shouldBe emptyList()
    }

    @Test
    fun `an unverified transfer does not offer it either, and verify neither fails nor logs`() {
        val moved = transfer()
        listOf(moved.out, moved.into).forEach { markUnverified(it.transaction.meta.id.value) }
        val vm = open(moved.out.transaction.meta.id.value)
        vm.state.value.detail!!
            .canVerify shouldBe false
        ShadowLog.clear()

        vm.verify()
        // A verify that was wrongly launched marks the screen busy at once and ends in core's refusal.
        awaitMain { !vm.state.value.busy }

        vm.state.value.failedAction shouldBe null
        logLines() shouldBe emptyList()
        stored(moved.out.transaction.meta.id.value)!!.state shouldBe TxnState.UNVERIFIED
    }

    @Test
    fun `a failing verify keeps the transaction unverified, shows the fixed failure and logs the enums only`() {
        val saved = expense()
        val id = saved.transaction.meta.id.value
        markUnverified(id)
        val vm = open(id)
        h.failure = IllegalStateException("disk full: Shopping")
        ShadowLog.clear()

        vm.verify()
        awaitMain { vm.state.value.failedAction != null }

        vm.state.value.failedAction shouldBe EntityAction.VERIFY
        stored(id)!!.state shouldBe TxnState.UNVERIFIED
        logLines() shouldBe listOf("entity_action_failed kind=TRANSACTION action=VERIFY")
    }

    // --- Resume

    @Test
    fun `the first resume after creation does not read again, and each later resume does`() {
        val saved = expense()
        val vm = open(saved.transaction.meta.id.value, wait = false)

        vm.onResume()
        awaitMain { vm.state.value.loaded }
        // A read queued behind the first one starts when the main looper next runs, and is counted on entry.
        shadowOf(Looper.getMainLooper()).idle()

        reads shouldBe 1

        h.blocking {
            h.kit.transactions.edit(
                saved.transaction.meta.id,
                TransactionDraft(
                    TransactionType.EXPENSE,
                    Paise(rs(500)),
                    ist(2026, 11, 14, 9),
                    world.bank.meta.id,
                    title = "Renamed",
                    lines = saved.lines.map { LineDraft(it.meta.id, it.amount, it.categoryId) },
                ),
            )
        }
        vm.onResume()
        awaitMain {
            vm.state.value.detail!!
                .transaction.title == "Renamed"
        }

        reads shouldBe 2
    }
}
