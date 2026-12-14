package dev.imagh.pft.app.ui.recurring

import dev.imagh.pft.app.log.EntityAction
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.app.testing.awaitSettled
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.recurring.OccurrenceState
import dev.imagh.pft.recurring.ProblemState
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.TemplateProblem
import dev.imagh.pft.recurring.TemplateRecord
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import org.junit.Test
import org.robolectric.shadows.ShadowLog
import java.time.LocalDate

/**
 * [RecurringDetailViewModel]'s reads, its not-found outcome and the confirm sheet it hosts (slice E E4d, plan ED11,
 * ED13, ED18), over real in-memory Room through the production wiring. The actions on the rule are in
 * [RecurringDetailActionsTest]. Today is 8 Dec 2026.
 */
internal class RecurringDetailViewModelTest : RecurringDetailViewModelTestBase() {
    private val dec1 = LocalDate.of(2026, 12, 1)
    private val jan1 = LocalDate.of(2027, 1, 1)
    private val feb1 = LocalDate.of(2027, 2, 1)

    private fun RecurringDetailViewModel.read() = checkNotNull(state.value.read)

    private fun RecurringDetailViewModel.openSheetAndWait(date: LocalDate) {
        openSheet(date)
        awaitMain { state.value.sheet != null }
    }

    // --- reading

    @Test
    fun `it reads the rule, its next date, its dates, the names of its references and today, in one transaction`() {
        val rent = rule("Rent", tags = setOf(world.trip.meta.id))
        catchUpNow()

        val vm = detail(rent)

        val read = vm.read()
        read.detail.rule.name shouldBe "Rent"
        read.detail.nextDue shouldBe jan1
        read.detail.recent.map { it.dueDate to it.state } shouldBe listOf(dec1 to OccurrenceState.PENDING)
        read.detail.problems.shouldBeEmpty()
        read.names.account shouldBe "HDFC"
        read.names.category shouldBe "Groceries"
        read.names.tags shouldBe listOf("Trip")
        vm.state.value.today shouldBe today
        vm.state.value.zone shouldBe zone
        vm.state.value.outcome shouldBe null
        readRuns.runs shouldBe 1
    }

    @Test
    fun `the history is part of the read, with the rule's rows, its dates' rows and the names they point at`() {
        val rent = rule("Rent", tags = setOf(world.trip.meta.id))
        catchUpNow()

        val history = checkNotNull(detail(rent).read().history)

        history.entries.map { it.entityType to it.action } shouldContainExactlyInAnyOrder
            listOf(
                "recurring_rule" to AuditAction.CREATE,
                "recurring_occurrence" to AuditAction.CREATE,
            )
        history.names.accounts shouldBe mapOf(world.bank.meta.id.value to "HDFC")
        history.names.categories shouldBe mapOf(world.groceries.meta.id.value to "Groceries")
        history.names.tags shouldBe mapOf(world.trip.meta.id.value to "Trip")
        history.names.users.values
            .toList() shouldBe listOf("Akash")
        history.names.devices.values
            .toList() shouldBe listOf("Pixel")
    }

    @Test
    fun `the history is read again with the rest after an action, and still in one transaction per read`() {
        val rent = rule("Rent")
        val vm = detail(rent)
        checkNotNull(vm.read().history).entries.size shouldBe 1

        vm.onAction(DetailAction.Pause)
        awaitMain { !vm.state.value.working }

        checkNotNull(vm.read().history).entries.map { it.action } shouldContainExactlyInAnyOrder
            listOf(AuditAction.CREATE, AuditAction.UPDATE)
        readRuns.runs shouldBe 2
    }

    @Test
    fun `the tags' names are sorted ignoring case, whatever order they were created or stored in`() {
        val extra =
            blocking {
                listOf("banana", "Apple", "cherry").map {
                    kit.tags
                        .create(it)
                        .meta.id
                }
            }
        val tagged = rule("Rent", tags = extra.toSet() + world.trip.meta.id + world.gift.meta.id)

        detail(tagged).read().names.tags shouldBe listOf("Apple", "banana", "cherry", "Gift", "Trip")
    }

    @Test
    fun `a transfer's destination account is named too`() {
        val transfer = rule("Save", type = TransactionType.TRANSFER)

        detail(transfer).read().names.toAccount shouldBe "SBI"
    }

    @Test
    fun `an id that names no live rule ends in not found with nothing read for a blank one`() {
        val deleted = rule("Gone")
        blocking { kit.recurring.delete(deleted.meta.id) }

        for (raw in listOf("no-such-rule", "r-1' OR '1'='1", deleted.meta.id.value)) {
            val vm = detail(raw)
            vm.state.value.outcome shouldBe DetailOutcome.NotFound
            vm.state.value.read shouldBe null
        }
        val before = readRuns.runs
        for (raw in listOf(null, "", "   ")) {
            val vm = detail(raw)
            vm.state.value.outcome shouldBe DetailOutcome.NotFound
        }
        readRuns.runs shouldBe before
    }

    @Test
    fun `an archived account is a problem the detail names, and the account keeps its name`() {
        val rent = rule("Rent")
        blocking { kit.accounts.archive(world.bank.meta.id) }

        val read = detail(rent).read()

        read.detail.problems shouldBe
            setOf(TemplateProblem(TemplateRecord.ACCOUNT, world.bank.meta.id.value, ProblemState.ARCHIVED))
        read.names.account shouldBe "HDFC"
    }

    @Test
    fun `a deleted category is a problem and is still named`() {
        val rent = rule("Rent")
        blocking { kit.categories.delete(world.groceries.meta.id) }

        val read = detail(rent).read()

        read.detail.problems shouldBe
            setOf(TemplateProblem(TemplateRecord.CATEGORY, world.groceries.meta.id.value, ProblemState.DELETED))
        read.names.category shouldBe "Groceries"
    }

    @Test
    fun `a created date whose transaction was deleted is no longer live, for a transaction and for a transfer`() {
        rule("Netflix", mode = RuleMode.AUTO)
        rule("Save", mode = RuleMode.AUTO, type = TransactionType.TRANSFER)
        catchUpNow()
        val netflix = blocking { kit.recurringOverview.lists(today) }.active.single { it.rule.name == "Netflix" }.rule
        val save = blocking { kit.recurringOverview.lists(today) }.active.single { it.rule.name == "Save" }.rule
        val netflixTx = blocking { kit.occurrenceRepository.forRule(netflix.meta.id).single() }.transactionId!!
        val saveTx = blocking { kit.occurrenceRepository.forRule(save.meta.id).single() }.transactionId!!

        detail(netflix).read().liveTransactions shouldBe setOf(netflixTx)
        detail(save).read().liveTransactions shouldBe setOf(saveTx)

        blocking {
            kit.transactions.delete(netflixTx)
            kit.transactions.delete(saveTx)
        }

        detail(netflix).read().liveTransactions.shouldBeEmpty()
        detail(save).read().liveTransactions.shouldBeEmpty()
    }

    @Test
    fun `the first resume after creation reads nothing, the second reads once`() {
        val vm = detail(rule("Rent"))
        readRuns.runs shouldBe 1

        vm.onResume()
        database.awaitSettled()
        readRuns.runs shouldBe 1

        vm.onResume()
        awaitMain { readRuns.runs == 2 }
        database.awaitSettled()
        readRuns.runs shouldBe 2
    }

    @Test
    fun `a resume after the rule was deleted elsewhere ends in not found`() {
        val rent = rule("Rent")
        val vm = detail(rent)
        blocking { kit.recurring.delete(rent.meta.id) }

        vm.onResume()
        vm.onResume()

        awaitMain { vm.state.value.outcome == DetailOutcome.NotFound }
        vm.state.value.read shouldBe null
    }

    // --- the confirm sheet

    @Test
    fun `skipping the next date from its sheet records it as skipped and the next date moves on`() {
        val rent = rule("Rent")
        catchUpNow()
        val vm = detail(rent)

        vm.openSheetAndWait(jan1)
        vm.state.value.sheet
            ?.dueDate shouldBe jan1
        vm.sheetDriver.skip()
        awaitMain { vm.state.value.sheet == null && vm.read().detail.nextDue == feb1 }

        vm
            .read()
            .detail.recent
            .map { it.dueDate to it.state } shouldBe
            listOf(jan1 to OccurrenceState.SKIPPED, dec1 to OccurrenceState.PENDING)
    }

    @Test
    fun `confirming the next date early with a changed amount adds a verified transaction and it is live`() {
        val rent = rule("Rent")
        catchUpNow()
        val vm = detail(rent)

        vm.openSheetAndWait(jan1)
        vm.sheetDriver.change(SheetChange.Amount("26,000"))
        vm.sheetDriver.confirm()
        awaitMain { vm.state.value.sheet == null && vm.read().detail.nextDue == feb1 }

        val created =
            vm
                .read()
                .detail.recent
                .single { it.dueDate == jan1 }
        created.state shouldBe OccurrenceState.CREATED
        vm.read().liveTransactions shouldBe setOf(created.transactionId)
    }

    @Test
    fun `a waiting date opens the sheet and confirming it creates the transaction`() {
        val rent = rule("Rent")
        catchUpNow()
        val vm = detail(rent)

        vm.openSheetAndWait(dec1)
        vm.sheetDriver.confirm()
        awaitMain {
            vm.state.value.sheet == null &&
                vm
                    .read()
                    .detail.recent
                    .single()
                    .state == OccurrenceState.CREATED
        }

        vm.read().liveTransactions.size shouldBe 1
    }

    @Test
    fun `a date the detail does not offer opens no sheet`() {
        val rent = rule("Rent")
        catchUpNow()
        blocking { kit.recurringCatchUp.skip(rent.meta.id, jan1, today) }
        val vm = detail(rent)

        // Neither a date no row mentions, nor one that was already skipped, nor the one after the next.
        for (date in listOf(LocalDate.of(2027, 3, 1), jan1, LocalDate.of(2026, 12, 15))) {
            vm.openSheet(date)
        }
        database.awaitSettled()
        awaitMain { true }

        vm.state.value.sheet shouldBe null
    }

    @Test
    fun `an automatic date that could not be added opens its sheet already without Confirm, saying why`() {
        val gym = rule("Gym", mode = RuleMode.AUTO)
        blocking { kit.accounts.archive(world.bank.meta.id) }
        catchUpNow()
        val vm = detail(gym)

        vm.openSheetAndWait(dec1)

        vm.state.value.sheet
            ?.reasons shouldBe setOf(BlockedReason(TemplateRecord.ACCOUNT, ProblemState.ARCHIVED))
        vm.state.value.sheet
            ?.canConfirm shouldBe false
    }

    @Test
    fun `a sheet failure shows the fixed message state and logs the action's code only`() {
        val rent = rule("Rent")
        catchUpNow()
        val vm = detail(rent)
        vm.openSheetAndWait(dec1)
        audit.failure = IllegalStateException("secret detail Rent 24310 HDFC")
        ShadowLog.clear()

        vm.sheetDriver.confirm()
        awaitMain { vm.state.value.failedAction != null }

        vm.state.value.failedAction shouldBe EntityAction.CONFIRM
        logged() shouldBe listOf("entity_action_failed kind=RECURRING_RULE action=CONFIRM")
        vm.failureShown()
        vm.state.value.failedAction shouldBe null
        vm.state.value.sheet
            ?.working shouldBe false
    }
}
