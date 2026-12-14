package dev.imagh.pft.app.ui.recurring

import dev.imagh.pft.app.data.QueryWorld
import dev.imagh.pft.app.data.audit.RoomAuditLog
import dev.imagh.pft.app.log.SafeLog
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.app.testing.closeWhenIdle
import dev.imagh.pft.app.ui.common.FieldError
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.audit.AuditEntry
import dev.imagh.pft.ledger.audit.AuditLog
import dev.imagh.pft.ledger.ids.TagId
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.RecurringRule
import dev.imagh.pft.recurring.RecurringRuleDraft
import dev.imagh.pft.recurring.RecurringRuleEdit
import dev.imagh.pft.recurring.RuleKind
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.schedule.Frequency
import dev.imagh.pft.recurring.schedule.RecurrenceSchedule
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.time.Clock
import java.time.Instant
import java.time.LocalDate

/**
 * [RecurringEditViewModel] over real in-memory Room through the production wiring ([RoomTestKit], slice E E4c, plan
 * ED4, ED17): what a valid form writes and audits, which field each refusal from core lands on, what an unexpected
 * failure keeps and logs, and what an edit reads and may change. The pure rules are `RecurringEditRulesTest`'s.
 * Today is 8 Dec 2026 (zone `Asia/Kolkata`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RecurringEditViewModelTest {
    private val database = TestDatabase.create()
    private val audit = FailsOnDemand(RoomAuditLog(database.auditDao()))
    private val kit = RoomTestKit(database, auditLog = audit)
    private val world = QueryWorld(kit)
    private val today = LocalDate.of(2026, 12, 8)
    private val now = Instant.parse("2026-12-08T06:30:00Z")

    @Before
    fun start() {
        blocking { world.start() }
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
        var failedAppends = 0
            private set

        override suspend fun append(entry: AuditEntry) {
            failure?.let {
                failedAppends++
                throw it
            }
            real.append(entry)
        }
    }

    private fun newForm(): RecurringEditViewModel = open(null)

    private fun editForm(
        rule: RecurringRule,
        rawId: String = rule.meta.id.value,
    ): RecurringEditViewModel = open(rawId)

    private fun open(rawId: String?): RecurringEditViewModel =
        RecurringEditViewModel(
            kit.recurring,
            kit.recurringOverview,
            RecurringEditLookups(kit.accounts, kit.categories, kit.tags),
            { Clock.fixed(now, RoomTestKit.ZONE) },
            rawId,
            kit.recurringCatchUp,
        ).also { awaitMain { it.state.value.loaded } }

    private fun RecurringEditViewModel.fill(
        name: String = "Rent",
        amount: String = "25,000",
    ) {
        onChange(RecurringEditChange.Name(name))
        onChange(RecurringEditChange.Amount(amount))
        onChange(RecurringEditChange.Account(world.bank.meta.id))
        onChange(RecurringEditChange.Category(world.groceries.meta.id))
    }

    private fun RecurringEditViewModel.saveAndWait() {
        submit()
        awaitMain { state.value.saved }
    }

    /** Submits and waits until the save has ended one way or another (not saved, not saving). */
    private fun RecurringEditViewModel.submitAndSettle() {
        submit()
        awaitMain { !state.value.saving }
    }

    private fun rules(): List<RecurringRule> = blocking { kit.recurringRuleRepository.allLive() }

    private fun trail(rule: RecurringRule) =
        blocking { kit.trailOf("recurring_rule", rule.meta.id.value) }.map { it.action }

    private fun logged() = ShadowLog.getLogs().filter { it.tag == SafeLog.TAG }.map { it.msg }

    private fun existing(
        name: String = "Rent",
        start: LocalDate = LocalDate.of(2026, 12, 1),
        type: TransactionType = TransactionType.EXPENSE,
    ): RecurringRule =
        blocking {
            kit.recurring.create(
                RecurringRuleDraft(
                    name = name,
                    kind = RuleKind.RECURRING,
                    type = type,
                    amount = Paise(2_500_000),
                    accountId = world.bank.meta.id,
                    toAccountId = if (type == TransactionType.TRANSFER) world.savings.meta.id else null,
                    categoryId = if (type == TransactionType.EXPENSE) world.groceries.meta.id else null,
                    tagIds = setOf(world.trip.meta.id),
                    schedule = RecurrenceSchedule(Frequency.MONTHLY, 1, start, null, null),
                    mode = RuleMode.CONFIRM,
                ),
                today,
            )
        }

    // --- opening a new form

    @Test
    fun `a new form opens loaded on today with the pickers' choices and asks first`() {
        val state = newForm().state.value
        state.editing shouldBe false
        state.notFound shouldBe false
        state.today shouldBe today
        state.startsOn shouldBe today
        state.mode shouldBe RuleMode.CONFIRM
        state.choices.accounts.map { it.name } shouldBe listOf("HDFC", "HDFC Card", "SBI")
        state.choices.expenseCategories
            .map { it.name }
            .contains("Groceries") shouldBe true
        state.choices.incomeCategories.map { it.name } shouldBe listOf("Salary")
        state.choices.tags.active
            .map { it.name } shouldBe listOf("Gift", "Trip")
    }

    // --- saving

    @Test
    fun `a valid form saves one active rule with what was typed and audits one create`() {
        val vm = newForm()
        vm.fill(name = "  Rent  ")
        vm.onChange(RecurringEditChange.Tags(setOf(world.trip.meta.id)))
        vm.onChange(RecurringEditChange.Every("2"))
        vm.onChange(RecurringEditChange.Starts(LocalDate.of(2026, 12, 20)))
        vm.onChange(RecurringEditChange.Mode(RuleMode.AUTO))

        vm.saveAndWait()

        val rule = rules().single()
        rule.name shouldBe "Rent"
        rule.kind shouldBe RuleKind.RECURRING
        rule.type shouldBe TransactionType.EXPENSE
        rule.amount shouldBe Paise(2_500_000)
        rule.accountId shouldBe world.bank.meta.id
        rule.categoryId shouldBe world.groceries.meta.id
        rule.tagIds shouldBe setOf(world.trip.meta.id)
        rule.frequency shouldBe Frequency.MONTHLY
        rule.repeatEvery shouldBe 2
        rule.startDate shouldBe LocalDate.of(2026, 12, 20)
        rule.mode shouldBe RuleMode.AUTO
        trail(rule) shouldBe listOf(AuditAction.CREATE)
        vm.state.value.saving shouldBe false
        logged() shouldBe emptyList()
    }

    @Test
    fun `a subscription saves as an expense named by its provider`() {
        val vm = newForm()
        vm.onChange(RecurringEditChange.Kind(RuleKind.SUBSCRIPTION))
        vm.fill(name = "Netflix", amount = "649")

        vm.saveAndWait()

        rules().single().let {
            it.kind shouldBe RuleKind.SUBSCRIPTION
            it.type shouldBe TransactionType.EXPENSE
            it.name shouldBe "Netflix"
        }
    }

    @Test
    fun `a transfer saves with its destination and no category`() {
        val vm = newForm()
        vm.fill(name = "Move to savings")
        vm.onChange(RecurringEditChange.Type(TransactionType.TRANSFER))
        vm.onChange(RecurringEditChange.Account(world.bank.meta.id))
        vm.onChange(RecurringEditChange.ToAccount(world.savings.meta.id))

        vm.saveAndWait()

        rules().single().let {
            it.type shouldBe TransactionType.TRANSFER
            it.toAccountId shouldBe world.savings.meta.id
            it.categoryId shouldBe null
        }
    }

    @Test
    fun `an invalid form saves nothing, shows every error and does not log`() {
        val vm = newForm()
        vm.onChange(RecurringEditChange.Every("100"))

        vm.submit()

        val state = vm.state.value
        state.name.error shouldBe FieldError.Required
        state.amount.error shouldBe FieldError.Required
        state.accountError shouldBe FieldError.Required
        state.every.error shouldBe FieldError.OutOfRange(1, 99)
        state.saving shouldBe false
        rules() shouldBe emptyList()
        logged() shouldBe emptyList()
    }

    @Test
    fun `a double tap on Save writes one rule`() {
        val vm = newForm()
        vm.fill()

        vm.submit()
        vm.submit()
        awaitMain { vm.state.value.saved }
        vm.submit()

        rules().size shouldBe 1
    }

    // --- refusals from core land on their field

    @Test
    fun `a transfer to its own account is refused on To account, saves nothing and logs nothing`() {
        val vm = newForm()
        vm.fill()
        vm.onChange(RecurringEditChange.Type(TransactionType.TRANSFER))
        vm.onChange(RecurringEditChange.ToAccount(world.bank.meta.id))

        vm.submitAndSettle()

        val state = vm.state.value
        state.toAccountError shouldBe FieldError.SameAccount
        state.accountError shouldBe null
        state.saved shouldBe false
        state.saveFailed shouldBe false
        rules() shouldBe emptyList()
        logged() shouldBe emptyList()
    }

    @Test
    fun `an account archived while the form was open is refused on Account`() {
        val vm = newForm()
        vm.fill()
        blocking { kit.accounts.archive(world.bank.meta.id) }

        vm.submitAndSettle()

        val state = vm.state.value
        state.accountError shouldBe FieldError.Unavailable
        state.toAccountError shouldBe null
        state.saveFailed shouldBe false
        rules() shouldBe emptyList()
        logged() shouldBe emptyList()
    }

    @Test
    fun `a transfer cannot tell which of its two accounts is archived, so both are marked`() {
        val vm = newForm()
        vm.fill()
        vm.onChange(RecurringEditChange.Type(TransactionType.TRANSFER))
        vm.onChange(RecurringEditChange.ToAccount(world.savings.meta.id))
        blocking { kit.accounts.archive(world.savings.meta.id) }

        vm.submitAndSettle()

        vm.state.value.accountError shouldBe FieldError.Unavailable
        vm.state.value.toAccountError shouldBe FieldError.Unavailable
        logged() shouldBe emptyList()
    }

    @Test
    fun `an archived category and a deleted tag are refused on their own fields`() {
        val vm = newForm()
        vm.fill()
        vm.onChange(RecurringEditChange.Tags(setOf(world.gift.meta.id)))
        blocking { kit.categories.archive(world.groceries.meta.id) }
        blocking { kit.tags.delete(world.gift.meta.id) }

        vm.submitAndSettle()

        val state = vm.state.value
        state.categoryError shouldBe FieldError.Unavailable
        state.accountError shouldBe null
        rules() shouldBe emptyList()

        // The category is fixed: now the tag is what core refuses.
        vm.onChange(RecurringEditChange.Category(null))
        vm.submitAndSettle()
        vm.state.value.tagsError shouldBe FieldError.Unavailable
        vm.state.value.categoryError shouldBe null
        logged() shouldBe emptyList()
    }

    @Test
    fun `a tag that does not exist is refused on Tags like a deleted one`() {
        val vm = newForm()
        vm.fill()
        vm.onChange(RecurringEditChange.Tags(setOf(TagId("no-such-tag"))))

        vm.submitAndSettle()

        vm.state.value.tagsError shouldBe FieldError.Unavailable
        vm.state.value.notFound shouldBe false
        logged() shouldBe emptyList()
    }

    @Test
    fun `a first date more than 366 days ago is refused on Starts and exactly 366 is saved`() {
        val vm = newForm()
        vm.fill()
        vm.onChange(RecurringEditChange.Starts(today.minusDays(367)))

        vm.submitAndSettle()

        vm.state.value.startsError shouldBe FieldError.StartTooOld(366)
        vm.state.value.saved shouldBe false
        rules() shouldBe emptyList()
        logged() shouldBe emptyList()

        vm.onChange(RecurringEditChange.Starts(today.minusDays(366)))
        vm.state.value.startsError shouldBe null
        vm.saveAndWait()
        rules().size shouldBe 1
    }

    // --- unexpected failure

    @Test
    fun `a failing audit keeps the text, resets saving, sets saveFailed and logs only the enum`() {
        val vm = newForm()
        vm.fill(name = "Secret Rent", amount = " 12,345 ")
        audit.failure = IllegalStateException("secret detail Secret Rent 12345 HDFC")
        ShadowLog.clear()

        vm.submit()
        awaitMain { vm.state.value.saveFailed }

        val state = vm.state.value
        audit.failedAppends shouldBe 1
        state.saving shouldBe false
        state.saved shouldBe false
        state.name.text shouldBe "Secret Rent"
        state.amount.text shouldBe " 12,345 "
        rules() shouldBe emptyList()
        logged() shouldBe listOf("entity_save_failed kind=RECURRING_RULE")
    }

    @Test
    fun `after a failure a retry saves once and editing a field clears the message`() {
        val vm = newForm()
        vm.fill()
        audit.failure = IllegalStateException("disk")
        vm.submit()
        awaitMain { vm.state.value.saveFailed }
        vm.onChange(RecurringEditChange.Name("Rent"))
        vm.state.value.saveFailed shouldBe false

        vm.submit()
        awaitMain { vm.state.value.saveFailed }
        audit.failure = null
        vm.saveAndWait()

        rules().size shouldBe 1
        vm.state.value.saveFailed shouldBe false
    }

    // --- editing

    @Test
    fun `an edit prefills the rule and keeps its fixed facts`() {
        val rule = existing(start = LocalDate.of(2026, 12, 1))

        val state = editForm(rule).state.value

        state.editing shouldBe true
        state.name.text shouldBe "Rent"
        state.amount.text shouldBe "25,000.00"
        state.accountId shouldBe world.bank.meta.id
        state.categoryId shouldBe world.groceries.meta.id
        state.tagIds shouldBe setOf(world.trip.meta.id)
        state.kind shouldBe RuleKind.RECURRING
        state.type shouldBe TransactionType.EXPENSE
        state.frequency shouldBe Frequency.MONTHLY
        state.every.text shouldBe "1"
        state.startsOn shouldBe LocalDate.of(2026, 12, 1)
        state.ends shouldBe RecurringEnds.NEVER
        state.mode shouldBe RuleMode.CONFIRM
    }

    @Test
    fun `a paused or cancelled rule can be edited too`() {
        val paused = existing("Paused")
        val cancelled = existing("Cancelled")
        blocking { kit.recurring.pause(paused.meta.id, today) }
        blocking { kit.recurring.cancel(cancelled.meta.id, today) }

        for (rule in listOf(paused, cancelled)) {
            val state = editForm(rule).state.value
            state.notFound shouldBe false
            state.name.text shouldBe rule.name
        }
    }

    @Test
    fun `an edit prefills an end date or a count as its end`() {
        val base = existing()
        val dated = blocking { kit.recurring.edit(base.meta.id, editOf(base).copy(endDate = LocalDate.of(2027, 6, 1))) }
        editForm(dated).state.value.let {
            it.ends shouldBe RecurringEnds.ON_DATE
            it.endsOn shouldBe LocalDate.of(2027, 6, 1)
        }

        val counted = blocking { kit.recurring.edit(base.meta.id, editOf(base).copy(maxCount = 12)) }
        editForm(counted).state.value.let {
            it.ends shouldBe RecurringEnds.AFTER_COUNT
            it.count.text shouldBe "12"
            it.endsOn shouldBe null
        }
    }

    @Test
    fun `changing the amount of an edit writes one audited update and leaves the fixed facts alone`() {
        val rule = existing()
        val vm = editForm(rule)
        vm.onChange(RecurringEditChange.Amount("30,000"))
        vm.onChange(RecurringEditChange.Every("9"))
        vm.onChange(RecurringEditChange.EveryUnit(Frequency.DAILY))
        vm.onChange(RecurringEditChange.Kind(RuleKind.SUBSCRIPTION))
        vm.onChange(RecurringEditChange.Starts(LocalDate.of(2026, 1, 1)))

        vm.saveAndWait()

        val saved = rules().single()
        saved.amount shouldBe Paise(3_000_000)
        saved.repeatEvery shouldBe 1
        saved.frequency shouldBe Frequency.MONTHLY
        saved.kind shouldBe RuleKind.RECURRING
        saved.startDate shouldBe LocalDate.of(2026, 12, 1)
        trail(saved) shouldBe listOf(AuditAction.CREATE, AuditAction.UPDATE)
    }

    @Test
    fun `an edit that changes nothing saves and writes nothing`() {
        val rule = existing()
        val vm = editForm(rule)

        vm.saveAndWait()

        trail(rule) shouldBe listOf(AuditAction.CREATE)
    }

    @Test
    fun `an edit can keep an account that was archived since, because it did not change`() {
        val rule = existing()
        blocking { kit.accounts.archive(world.bank.meta.id) }
        val vm = editForm(rule)
        vm.onChange(RecurringEditChange.Name("Rent, new flat"))

        vm.saveAndWait()

        rules().single().name shouldBe "Rent, new flat"
    }

    @Test
    fun `an unknown, blank, deleted or malformed id is not found and nothing is read as an id`() {
        val rule = existing()
        val deleted = existing("Gone")
        blocking { kit.recurring.delete(deleted.meta.id) }

        for (raw in listOf("", "  ", "no-such-rule", "r' OR '1'='1", deleted.meta.id.value)) {
            editForm(rule, raw).state.value.notFound shouldBe true
        }
    }

    @Test
    fun `a rule deleted while its edit was open ends the form as not found and logs nothing`() {
        val rule = existing()
        val vm = editForm(rule)
        vm.onChange(RecurringEditChange.Name("Renamed"))
        blocking { kit.recurring.delete(rule.meta.id) }

        vm.submitAndSettle()

        vm.state.value.notFound shouldBe true
        vm.state.value.saveFailed shouldBe false
        logged() shouldBe emptyList()
    }

    private fun editOf(rule: RecurringRule) =
        RecurringRuleEdit(
            rule.name,
            rule.amount,
            rule.accountId,
            rule.toAccountId,
            rule.categoryId,
            rule.tagIds,
            rule.endDate,
            rule.maxCount,
            rule.mode,
        )
}
