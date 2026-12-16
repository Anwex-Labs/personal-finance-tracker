package dev.imagh.pft.app.ui.recurring

import dev.imagh.pft.app.ui.common.FieldError
import dev.imagh.pft.app.ui.common.FieldState
import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.TagId
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.RuleKind
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.schedule.Frequency
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.LocalDate

/**
 * The recurring form's pure rules (slice E E4c, plan ED17): what a change does to the form, and which fields a
 * valid form needs. No Room and no clock: the form is built by hand and "today" is 8 Dec 2026. What reaches core
 * and comes back refused is `RecurringEditViewModelTest`'s.
 */
class RecurringEditRulesTest {
    private val today = LocalDate.of(2026, 12, 8)
    private val bank = AccountId("bank")
    private val card = AccountId("card")

    private val blank = RecurringEditUiState(loaded = true, today = today, startsOn = today)

    /** A form that is valid as it stands: a monthly expense of Rs 25,000 called Rent. */
    private val valid =
        blank
            .after(RecurringEditChange.Name("Rent"))
            .after(RecurringEditChange.Amount("25,000"))
            .after(RecurringEditChange.Account(bank))

    /** The values of a verdict that must have some. */
    private val RecurringEditVerdict.v: RecurringValues get() = checkNotNull(values) { "the form was refused" }

    private fun RecurringEditUiState.all(vararg changes: RecurringEditChange) =
        changes.fold(this) { state, change -> state.after(change) }

    private fun RecurringEditUiState.counted(text: String) =
        all(RecurringEditChange.Ends(RecurringEnds.AFTER_COUNT), RecurringEditChange.Count(text))

    // --- defaults

    @Test
    fun `a new rule asks first, repeats every 1 month from today, never ends and is an expense`() {
        blank.mode shouldBe RuleMode.CONFIRM
        blank.every.text shouldBe "1"
        blank.frequency shouldBe Frequency.MONTHLY
        blank.startsOn shouldBe today
        blank.ends shouldBe RecurringEnds.NEVER
        blank.kind shouldBe RuleKind.RECURRING
        blank.type shouldBe TransactionType.EXPENSE
        blank.isSubscription shouldBe false
    }

    // --- kind and type

    @Test
    fun `a subscription is an expense called by its provider, whatever type was chosen before`() {
        val form =
            blank.all(
                RecurringEditChange.Type(TransactionType.TRANSFER),
                RecurringEditChange.ToAccount(card),
                RecurringEditChange.Kind(RuleKind.SUBSCRIPTION),
            )
        form.isSubscription shouldBe true
        form.type shouldBe TransactionType.EXPENSE
        form.toAccountId shouldBe null
    }

    @Test
    fun `a subscription refuses another type`() {
        val form =
            blank.all(RecurringEditChange.Kind(RuleKind.SUBSCRIPTION), RecurringEditChange.Type(TransactionType.INCOME))
        form.type shouldBe TransactionType.EXPENSE
    }

    @Test
    fun `an EMI kind is never adopted by the form, because an EMI rule is managed from its loan`() {
        val form = blank.all(RecurringEditChange.Kind(RuleKind.SUBSCRIPTION), RecurringEditChange.Kind(RuleKind.EMI))

        form.kind shouldBe RuleKind.SUBSCRIPTION
        blank.all(RecurringEditChange.Kind(RuleKind.EMI)).kind shouldBe RuleKind.RECURRING
    }

    @Test
    fun `back to repeating lets the type change again`() {
        val form =
            blank.all(
                RecurringEditChange.Kind(RuleKind.SUBSCRIPTION),
                RecurringEditChange.Kind(RuleKind.RECURRING),
                RecurringEditChange.Type(TransactionType.INCOME),
            )
        form.type shouldBe TransactionType.INCOME
    }

    @Test
    fun `choosing a transfer drops the category and switching back drops the destination`() {
        val transfer =
            blank.all(
                RecurringEditChange.Category(CategoryId("food")),
                RecurringEditChange.Type(TransactionType.TRANSFER),
                RecurringEditChange.ToAccount(card),
            )
        transfer.categoryId shouldBe null
        transfer.toAccountId shouldBe card

        val back = transfer.after(RecurringEditChange.Type(TransactionType.EXPENSE))
        back.toAccountId shouldBe null
        back.toAccountError shouldBe null
    }

    @Test
    fun `switching between expense and income drops the category, which belongs to the other kind`() {
        val form =
            blank.all(
                RecurringEditChange.Category(CategoryId("food")),
                RecurringEditChange.Type(TransactionType.INCOME),
            )
        form.categoryId shouldBe null
    }

    @Test
    fun `category and destination changes do nothing where the type has none`() {
        val expense = blank.after(RecurringEditChange.ToAccount(card))
        expense.toAccountId shouldBe null
        val transfer = blank.after(RecurringEditChange.Type(TransactionType.TRANSFER))
        transfer.after(RecurringEditChange.Category(CategoryId("food"))).categoryId shouldBe null
    }

    // --- every

    @Test
    fun `every accepts 1 and 99 and trims spaces`() {
        for (text in listOf("1", "99", " 7 ")) {
            val verdict = valid.after(RecurringEditChange.Every(text)).validated()
            verdict.state.every.error shouldBe null
            verdict.v.schedule.every shouldBe text.trim().toInt()
        }
    }

    @Test
    fun `every refuses 0, 100 and anything that is not plain ASCII digits`() {
        // Arabic-Indic three, full-width one, a sign, a decimal, a space inside, an overflow.
        for (text in listOf("0", "00", "100", "٣", "１", "+1", "-1", "1.5", "1 2", "99999999999999999999")) {
            val verdict = valid.after(RecurringEditChange.Every(text)).validated()
            verdict.state.every.error shouldBe FieldError.OutOfRange(1, 99)
            verdict.values shouldBe null
        }
    }

    @Test
    fun `a blank every is required, and the text is never altered`() {
        val verdict = valid.after(RecurringEditChange.Every("  ")).validated()
        verdict.state.every.error shouldBe FieldError.Required
        verdict.state.every.text shouldBe "  "
    }

    // --- ends

    @Test
    fun `after a number of times accepts 1 and 1200`() {
        for (text in listOf("1", "1200")) {
            val verdict = valid.counted(text).validated()
            verdict.state.count.error shouldBe null
            verdict.v.edit.maxCount shouldBe text.toInt()
        }
    }

    @Test
    fun `after a number of times refuses 0, 1201 and non-ASCII digits, and blank is required`() {
        for (text in listOf("0", "1201", "١", "１", "-3", "1e2")) {
            val verdict = valid.counted(text).validated()
            verdict.state.count.error shouldBe FieldError.OutOfRange(1, 1200)
            verdict.values shouldBe null
        }
        valid
            .counted("")
            .validated()
            .state.count.error shouldBe FieldError.Required
    }

    @Test
    fun `a count typed and then abandoned for another end is dropped, not checked and not saved`() {
        val abandoned = valid.counted("0").after(RecurringEditChange.Ends(RecurringEnds.NEVER))

        abandoned.count shouldBe FieldState()
        val verdict = abandoned.validated()
        verdict.state.count.error shouldBe null
        verdict.v.edit.maxCount shouldBe null
        verdict.v.edit.endDate shouldBe null
        // Coming back to it starts blank, not on the old text.
        abandoned.after(RecurringEditChange.Ends(RecurringEnds.AFTER_COUNT)).count shouldBe FieldState()
    }

    @Test
    fun `a count or an end date picked while another end is chosen changes nothing`() {
        valid.all(RecurringEditChange.Count("5")).count shouldBe FieldState()
        valid.all(RecurringEditChange.EndsOn(today)).endsOn shouldBe null
        valid.counted("5").all(RecurringEditChange.EndsOn(today)).endsOn shouldBe null
    }

    @Test
    fun `a stale end date or count on a rule that never ends is neither checked nor saved`() {
        val stale = valid.copy(endsOn = today.minusDays(30), count = FieldState("0"))

        val verdict = stale.validated()

        verdict.state.endsError shouldBe null
        verdict.state.count.error shouldBe null
        verdict.v.edit.endDate shouldBe null
        verdict.v.edit.maxCount shouldBe null
    }

    @Test
    fun `an end date opens a year after the first date and is saved`() {
        val form = valid.after(RecurringEditChange.Ends(RecurringEnds.ON_DATE))
        form.endsOn shouldBe LocalDate.of(2027, 12, 8)
        form
            .validated()
            .v.edit.endDate shouldBe LocalDate.of(2027, 12, 8)
    }

    @Test
    fun `an end date on the first date is valid and one before it is refused`() {
        val on = valid.all(RecurringEditChange.Ends(RecurringEnds.ON_DATE), RecurringEditChange.EndsOn(today))
        on.validated().state.endsError shouldBe null
        val before = on.after(RecurringEditChange.EndsOn(today.minusDays(1))).validated()
        before.state.endsError shouldBe FieldError.EndsBeforeStart
        before.values shouldBe null
    }

    @Test
    fun `moving the first date past the end date is refused on the end`() {
        val form =
            valid.all(
                RecurringEditChange.Ends(RecurringEnds.ON_DATE),
                RecurringEditChange.EndsOn(today.plusDays(3)),
                RecurringEditChange.Starts(today.plusDays(4)),
            )
        form.validated().state.endsError shouldBe FieldError.EndsBeforeStart
    }

    // --- the other fields

    @Test
    fun `a blank name, a bad amount and a missing account each show their own error at once`() {
        val verdict =
            blank.all(RecurringEditChange.Amount("0")).validated()
        verdict.state.name.error shouldBe FieldError.Required
        verdict.state.amount.error shouldBe FieldError.InvalidAmount
        verdict.state.accountError shouldBe FieldError.Required
        verdict.values shouldBe null
    }

    @Test
    fun `a transfer needs its destination`() {
        val form = valid.after(RecurringEditChange.Type(TransactionType.TRANSFER))
        val verdict = form.validated()
        verdict.state.toAccountError shouldBe FieldError.Required
        verdict.values shouldBe null
        form
            .after(RecurringEditChange.ToAccount(card))
            .validated()
            .v.edit.toAccountId shouldBe card
    }

    @Test
    fun `a leftover category on a transfer or destination on another type is never carried`() {
        val transfer = valid.copy(type = TransactionType.TRANSFER, toAccountId = card, categoryId = CategoryId("food"))
        transfer
            .validated()
            .v.edit.categoryId shouldBe null
        val expense = valid.copy(toAccountId = card, categoryId = CategoryId("food"))
        expense
            .validated()
            .v.edit.toAccountId shouldBe null
        expense
            .validated()
            .v.edit.categoryId shouldBe CategoryId("food")
    }

    @Test
    fun `a valid form carries what was typed, trimmed, in paise`() {
        val values =
            valid
                .all(
                    RecurringEditChange.Name("  Rent  "),
                    RecurringEditChange.Category(CategoryId("home")),
                    RecurringEditChange.Tags(setOf(TagId("t1"))),
                    RecurringEditChange.Every("2"),
                    RecurringEditChange.EveryUnit(Frequency.WEEKLY),
                    RecurringEditChange.Mode(RuleMode.AUTO),
                ).validated()
                .v
        values.edit.name shouldBe "Rent"
        values.edit.amount shouldBe Paise(2_500_000)
        values.edit.categoryId shouldBe CategoryId("home")
        values.edit.tagIds shouldBe setOf(TagId("t1"))
        values.schedule.every shouldBe 2
        values.schedule.frequency shouldBe Frequency.WEEKLY
        values.edit.mode shouldBe RuleMode.AUTO
        values.schedule.start shouldBe today
    }

    @Test
    fun `every change clears the save-failed message, and an edited field clears its error`() {
        val failed = valid.copy(saveFailed = true, name = valid.name.copy(error = FieldError.Required))
        val next = failed.after(RecurringEditChange.Name("Rent"))
        next.saveFailed shouldBe false
        next.name.error shouldBe null
    }

    // --- editing

    private val editing = valid.copy(editing = true, kind = RuleKind.SUBSCRIPTION, frequency = Frequency.YEARLY)

    @Test
    fun `an edit ignores the kind, type, repeats and first date, which are fixed once created`() {
        val form =
            editing.all(
                RecurringEditChange.Kind(RuleKind.RECURRING),
                RecurringEditChange.Type(TransactionType.INCOME),
                RecurringEditChange.Every("5"),
                RecurringEditChange.EveryUnit(Frequency.DAILY),
                RecurringEditChange.Starts(today.plusDays(9)),
            )
        form shouldBe editing
    }

    @Test
    fun `an edit can still change the end and the mode`() {
        val form =
            editing.all(RecurringEditChange.Ends(RecurringEnds.ON_DATE), RecurringEditChange.Mode(RuleMode.AUTO))
        form.ends shouldBe RecurringEnds.ON_DATE
        form.mode shouldBe RuleMode.AUTO
    }
}
