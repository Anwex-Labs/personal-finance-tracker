package dev.imagh.pft.app.ui.goals

import dev.imagh.pft.app.data.QueryWorld.Companion.ist
import dev.imagh.pft.app.data.audit.RoomAuditLog
import dev.imagh.pft.app.log.SafeLog
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.awaitMain
import dev.imagh.pft.app.testing.awaitSettled
import dev.imagh.pft.app.ui.common.FieldError
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.audit.AuditEntry
import dev.imagh.pft.ledger.audit.AuditLog
import dev.imagh.pft.ledger.goal.Goal
import dev.imagh.pft.ledger.goal.GoalDraft
import dev.imagh.pft.ledger.validation.LedgerLimits
import dev.imagh.pft.money.Paise
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.time.Clock
import java.time.LocalDate

/**
 * [GoalEditViewModel] over real in-memory Room through the production wiring: what each field refuses, what a create
 * and an edit write and audit (the stored goal and the trail are read back), and what an early, repeated or failed
 * save does. "Today" is 22 Nov 2026 in Kolkata. The ViewModel runs on the main dispatcher, so tests wait with
 * [awaitMain].
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GoalEditViewModelTest {
    private val database = TestDatabase.create()
    private val audit = FailsOnDemand(RoomAuditLog(database.auditDao()))
    private val kit = RoomTestKit(database, auditLog = audit)
    private val now = Clock.fixed(ist(2026, 11, 22, 10), RoomTestKit.ZONE)
    private val march = LocalDate.of(2027, 3, 31)

    @Before
    fun setUpIdentity() {
        blocking { kit.initialise() }
    }

    @After
    fun closeDatabase() = database.close()

    // --- A new goal

    @Test
    fun `a new form is ready at once, empty and with no target date`() {
        val state = form().state.value

        state.editing shouldBe false
        state.loaded shouldBe true
        state.notFound shouldBe false
        state.name.text shouldBe ""
        state.target.text shouldBe ""
        state.targetDate shouldBe null
        state.savedBefore.text shouldBe ""
    }

    @Test
    fun `a goal is stored with its trimmed name, target, date and amount already saved`() {
        val vm = form()
        vm.fill(name = "  Emergency fund \n", target = " ₹1,00,000 ", saved = " 40,000 ")
        vm.onChange(GoalEditChange.TargetDate(march))

        vm.saveAndWait()

        val stored = goalRows().single()
        stored.name shouldBe "Emergency fund"
        stored.targetAmount shouldBe Paise(1_00_000_00)
        stored.targetDate shouldBe march
        stored.savedBeforeTracking shouldBe Paise(40_000_00)
        trail(stored) shouldBe listOf(AuditAction.CREATE)
    }

    @Test
    fun `already saved left blank is stored as zero, and a date never picked as none`() {
        val vm = form()
        vm.fill(saved = "  ")

        vm.saveAndWait()

        val stored = goalRows().single()
        stored.savedBeforeTracking shouldBe Paise.ZERO
        stored.targetDate shouldBe null
    }

    @Test
    fun `a target date in the past is saved as picked`() {
        val past = LocalDate.of(2020, 1, 1)
        val vm = form()
        vm.fill()
        vm.onChange(GoalEditChange.TargetDate(past))

        vm.saveAndWait()

        goalRows().single().targetDate shouldBe past
    }

    @Test
    fun `a picked target date that is then cleared saves none`() {
        val vm = form()
        vm.fill()
        vm.onChange(GoalEditChange.TargetDate(march))
        vm.onChange(GoalEditChange.TargetDate(null))

        vm.saveAndWait()

        goalRows().single().targetDate shouldBe null
    }

    @Test
    fun `the smallest and the largest amounts are accepted`() {
        val vm = form()
        vm.fill(target = "0.01", saved = "1,00,00,00,00,000")

        vm.saveAndWait()

        val stored = goalRows().single()
        stored.targetAmount shouldBe Paise(1)
        stored.savedBeforeTracking shouldBe Paise.MAX_AMOUNT

        val largest = form()
        largest.fill(name = "House", target = "1,00,00,00,00,000", saved = "0")
        largest.saveAndWait()

        goalRows().single { it.name == "House" }.targetAmount shouldBe Paise.MAX_AMOUNT
    }

    // --- What a field refuses

    @Test
    fun `a blank name and a blank target both show Required at once, and nothing is saved`() {
        val vm = form()
        vm.fill(name = "  ", target = " ", saved = "")

        vm.assertRefused()

        vm.state.value.name.error shouldBe FieldError.Required
        vm.state.value.target.error shouldBe FieldError.Required
        vm.state.value.savedBefore.error shouldBe null
    }

    @Test
    fun `an over-long name shows the limit and keeps what was typed`() {
        val long = "n".repeat(LedgerLimits.MAX_NAME_LENGTH + 1)
        val vm = form()
        vm.fill(name = long)

        vm.assertRefused()

        vm.state.value.name.error shouldBe FieldError.TooLong(LedgerLimits.MAX_NAME_LENGTH)
        vm.state.value.name.text shouldBe long
    }

    @Test
    fun `a target that is zero, unreadable or over the limit is refused on the target`() {
        listOf("0", "0.00", "-5", "abc", "1.234", "1,00,00,00,00,001").forEach { text ->
            val vm = form()
            vm.fill(target = text)

            vm.assertRefused()

            vm.state.value.target.error shouldBe FieldError.InvalidAmount
            vm.state.value.target.text shouldBe text
            vm.state.value.name.error shouldBe null
        }
    }

    @Test
    fun `already saved that is unreadable or over the limit is refused, never saved as zero`() {
        listOf("abc", "-1", "1.234", "1,00,00,00,00,001").forEach { text ->
            val vm = form()
            vm.fill(saved = text)

            vm.assertRefused()

            vm.state.value.savedBefore.error shouldBe FieldError.InvalidAmount
            vm.state.value.savedBefore.text shouldBe text
            vm.state.value.target.error shouldBe null
        }
    }

    @Test
    fun `a name an archived goal has, in any case, is refused on the name field and nothing is logged`() {
        val old = create(name = "Goa trip")
        blocking { kit.goals.archive(old.meta.id) }
        val vm = form()
        vm.fill(name = "goa TRIP")
        ShadowLog.clear()

        vm.submit()
        awaitMain { vm.state.value.name.error != null }

        vm.state.value.name.error shouldBe FieldError.Duplicate
        vm.state.value.saving shouldBe false
        vm.state.value.saved shouldBe false
        vm.state.value.saveFailed shouldBe false
        goalRows().size shouldBe 1
        appLogs() shouldBe emptyList()
    }

    @Test
    fun `an edit of a field clears its own error only`() {
        val vm = form()
        vm.fill(name = "", target = "0", saved = "x")
        vm.submit()

        vm.onChange(GoalEditChange.Name("A"))
        vm.state.value.name.error shouldBe null
        vm.state.value.target.error shouldBe FieldError.InvalidAmount
        vm.onChange(GoalEditChange.Target("1"))
        vm.state.value.target.error shouldBe null
        vm.state.value.savedBefore.error shouldBe FieldError.InvalidAmount
        vm.onChange(GoalEditChange.SavedBefore("2"))
        vm.state.value.savedBefore.error shouldBe null
    }

    // --- Edit

    @Test
    fun `an edit is prefilled with every stored value, amounts with paise`() {
        val goal = create(target = 1_00_000_50, date = march, saved = 40_000_00)

        val state = form(goal.meta.id.value).state.value

        state.editing shouldBe true
        state.notFound shouldBe false
        state.name.text shouldBe "Emergency fund"
        state.target.text shouldBe "1,00,000.50"
        state.targetDate shouldBe march
        state.savedBefore.text shouldBe "40,000.00"
    }

    @Test
    fun `nothing saved before and no date are prefilled as blank and none`() {
        val goal = create(date = null, saved = 0)

        val state = form(goal.meta.id.value).state.value

        state.savedBefore.text shouldBe ""
        state.targetDate shouldBe null
    }

    @Test
    fun `saving an unchanged goal writes nothing`() {
        val dated = create(target = Paise.MAX_AMOUNT.value, date = march, saved = 1)
        val plain = create(name = "Phone", date = null, saved = 0)
        val written = auditRowCount()

        listOf(dated, plain).forEach { goal -> form(goal.meta.id.value).saveAndWait() }

        auditRowCount() shouldBe written
        goalRows().toSet() shouldBe setOf(dated, plain)
    }

    @Test
    fun `a new target writes one audited update and keeps everything else`() {
        val goal = create(date = march, saved = 40_000_00)
        val written = auditRowCount()
        val vm = form(goal.meta.id.value)
        vm.onChange(GoalEditChange.Target("1,50,000"))

        vm.saveAndWait()

        val stored = goalRows().single()
        stored.targetAmount shouldBe Paise(1_50_000_00)
        stored.name shouldBe goal.name
        stored.targetDate shouldBe march
        stored.savedBeforeTracking shouldBe Paise(40_000_00)
        trail(stored) shouldBe listOf(AuditAction.CREATE, AuditAction.UPDATE)
        auditRowCount() shouldBe written + 1
    }

    @Test
    fun `every field of an archived goal can be changed, the date and amount cleared, and it stays archived`() {
        val goal = create(date = march, saved = 40_000_00)
        blocking { kit.goals.archive(goal.meta.id) }
        val vm = form(goal.meta.id.value)
        vm.onChange(GoalEditChange.Name("Rainy day"))
        vm.onChange(GoalEditChange.Target("2,000"))
        vm.onChange(GoalEditChange.TargetDate(null))
        vm.onChange(GoalEditChange.SavedBefore(""))

        vm.saveAndWait()

        val stored = goalRows().single()
        stored.meta.id shouldBe goal.meta.id
        stored.name shouldBe "Rainy day"
        stored.targetAmount shouldBe Paise(2_000_00)
        stored.targetDate shouldBe null
        stored.savedBeforeTracking shouldBe Paise.ZERO
        stored.meta.archivedAt shouldNotBe null
    }

    @Test
    fun `a goal may re-case its own name but not take another's`() {
        val goal = create(name = "Goa trip")
        create(name = "Phone")
        val recased = form(goal.meta.id.value)
        recased.onChange(GoalEditChange.Name("GOA trip"))
        recased.saveAndWait()

        val taken = form(goal.meta.id.value)
        taken.onChange(GoalEditChange.Name("phone"))
        taken.submit()
        awaitMain { taken.state.value.name.error != null }

        taken.state.value.name.error shouldBe FieldError.Duplicate
        goalRows().map { it.name }.sorted() shouldBe listOf("GOA trip", "Phone")
    }

    @Test
    fun `an unknown, blank or deleted id is not found, and a save then writes nothing`() {
        val gone = create(name = "Gone")
        blocking { kit.goals.delete(gone.meta.id) }
        val written = auditRowCount()

        listOf("nope", "", "  ", gone.meta.id.value).forEach { id ->
            val vm = form(id)
            vm.fill(name = "Other")
            vm.submit()
            settle()

            vm.state.value.notFound shouldBe true
            vm.state.value.saving shouldBe false
            vm.state.value.saved shouldBe false
        }

        goalRows() shouldBe emptyList()
        auditRowCount() shouldBe written
    }

    @Test
    fun `a goal deleted while its form was open ends in not found with nothing logged`() {
        val goal = create()
        val vm = form(goal.meta.id.value)
        blocking { kit.goals.delete(goal.meta.id) }
        ShadowLog.clear()

        vm.onChange(GoalEditChange.Name("Late"))
        vm.submit()
        awaitMain { vm.state.value.notFound }

        vm.state.value.saving shouldBe false
        vm.state.value.saveFailed shouldBe false
        goalRows() shouldBe emptyList()
        appLogs() shouldBe emptyList()
    }

    // --- One save

    @Test
    fun `a save tapped before the goal has been read creates no second goal`() {
        val goal = create()
        val vm = GoalEditViewModel(kit.goals, kit.goalOverview, { now }, goal.meta.id.value)
        vm.state.value.loaded shouldBe false

        vm.fill(name = "Second")
        vm.submit()
        awaitMain { vm.state.value.loaded }
        settle()

        goalRows() shouldBe listOf(goal)
    }

    @Test
    fun `a second tap while saving is ignored`() {
        val vm = form()
        vm.fill()

        vm.submit()
        vm.state.value.saving shouldBe true
        vm.onChange(GoalEditChange.Name("Second"))
        vm.submit()
        awaitMain { vm.state.value.saved }
        settle()

        goalRows().map { it.name } shouldBe listOf("Emergency fund")
    }

    @Test
    fun `a tap after the goal is saved is ignored`() {
        val vm = form()
        vm.fill()
        vm.saveAndWait()

        vm.onChange(GoalEditChange.Name("Second"))
        vm.submit()
        settle()

        goalRows().map { it.name } shouldBe listOf("Emergency fund")
    }

    @Test
    fun `an unexpected failure keeps the text, shows the fixed message, logs only the kind and can be retried`() {
        val vm = form()
        vm.fill(name = "Secret fund", target = "12,345", saved = "678")
        audit.failure = IllegalStateException("Secret fund 12,345")
        ShadowLog.clear()

        vm.submit()
        awaitMain { vm.state.value.saveFailed }

        vm.state.value.saving shouldBe false
        vm.state.value.saved shouldBe false
        vm.state.value.name.text shouldBe "Secret fund"
        vm.state.value.target.text shouldBe "12,345"
        vm.state.value.savedBefore.text shouldBe "678"
        vm.state.value.name.error shouldBe null
        goalRows() shouldBe emptyList()
        appLogs() shouldBe listOf("entity_save_failed kind=GOAL")

        audit.failure = null
        vm.saveAndWait()

        vm.state.value.saveFailed shouldBe false
        goalRows().size shouldBe 1
    }

    @Test
    fun `any edit, the date included, clears the save-failed message`() {
        val changes =
            listOf(
                GoalEditChange.Name("A"),
                GoalEditChange.Target("2"),
                GoalEditChange.TargetDate(march),
                GoalEditChange.SavedBefore("1"),
            )
        audit.failure = IllegalStateException("disk")

        changes.forEach { change ->
            val vm = form()
            vm.fill()
            vm.submit()
            awaitMain { vm.state.value.saveFailed }

            vm.onChange(change)

            vm.state.value.saveFailed shouldBe false
        }
    }

    // --- Helpers

    private fun <T> blocking(block: suspend () -> T): T = runBlocking { block() }

    private fun form(id: String? = null): GoalEditViewModel =
        GoalEditViewModel(kit.goals, kit.goalOverview, { now }, id)
            .also { vm -> awaitMain { vm.state.value.loaded } }

    private fun GoalEditViewModel.fill(
        name: String = "Emergency fund",
        target: String = "1,00,000",
        saved: String = "",
    ) {
        onChange(GoalEditChange.Name(name))
        onChange(GoalEditChange.Target(target))
        onChange(GoalEditChange.SavedBefore(saved))
    }

    private fun GoalEditViewModel.saveAndWait() {
        submit()
        awaitMain { state.value.saved }
        settle()
    }

    /** A save the fields refuse: it never starts, and the database is as it was. */
    private fun GoalEditViewModel.assertRefused() {
        val written = auditRowCount()
        val goals = goalRows()
        submit()
        state.value.saving shouldBe false
        settle()
        state.value.saved shouldBe false
        state.value.saveFailed shouldBe false
        goalRows() shouldBe goals
        auditRowCount() shouldBe written
    }

    private fun settle() {
        database.awaitSettled()
        awaitMain { true }
    }

    private fun create(
        name: String = "Emergency fund",
        target: Long = 1_00_000_00,
        date: LocalDate? = null,
        saved: Long = 0,
    ): Goal = blocking { kit.goals.create(GoalDraft(name, Paise(target), date, Paise(saved))) }

    private fun goalRows(): List<Goal> = blocking { kit.goalRepository.allLive() }

    private fun trail(goal: Goal) = blocking { kit.trailOf("goal", goal.meta.id.value) }.map { it.action }

    private fun auditRowCount(): Long =
        database.openHelper.readableDatabase.query("SELECT COUNT(*) FROM audit_entry").use { cursor ->
            cursor.moveToFirst()
            cursor.getLong(0)
        }

    private fun appLogs() = ShadowLog.getLogs().filter { it.tag == SafeLog.TAG }.map { it.msg }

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
}
