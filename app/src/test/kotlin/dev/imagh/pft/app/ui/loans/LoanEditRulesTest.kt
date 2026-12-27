package dev.imagh.pft.app.ui.loans

import dev.imagh.pft.R
import dev.imagh.pft.app.ui.common.FieldError
import dev.imagh.pft.app.ui.common.FieldState
import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.RuleMode
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.LocalDate

/**
 * The loan form's pure rules (slice F6b, plan FD2, FD13, §12 Q3, Q4, Q10, Q11): what a change does to the form, which
 * fields a valid form needs and where each refusal from core lands. No Room and no clock: the form is built by hand
 * and "today" is 8 Dec 2026. What reaches core and comes back refused is `LoanEditViewModelTest`'s.
 */
class LoanEditRulesTest {
    private val today = LocalDate.of(2026, 12, 8)
    private val bank = AccountId("bank")
    private val card = AccountId("card")

    private val blank = LoanEditUiState(loaded = true, today = today, firstEmiOn = today)

    /** A form that is valid as it stands: HDFC Bank, Rs 25,000 a month, first EMI 5 Jan 2023, paid from the bank. */
    private val valid =
        blank.all(
            LoanEditChange.Lender("HDFC Bank"),
            LoanEditChange.EmiAmount("25,000"),
            LoanEditChange.FirstEmi(LocalDate.of(2023, 1, 5)),
            LoanEditChange.PaysFrom(bank),
        )

    private fun LoanEditUiState.all(vararg changes: LoanEditChange) =
        changes.fold(this) { state, change -> state.after(change) }

    private val LoanEditVerdict.v: LoanValues get() = checkNotNull(values) { "the form was refused" }

    /** A loaded edit of a loan that has a schedule: its facts are the first EMI date and 36 paid. */
    private val editing =
        valid
            .all(LoanEditChange.EmisPaid("36"), LoanEditChange.Tenure("240"))
            .copy(editing = true)

    // --- defaults

    @Test
    fun `a new loan tracks its EMIs, asks first, has none paid and no tenure`() {
        blank.tracking shouldBe true
        blank.mode shouldBe RuleMode.CONFIRM
        blank.emisPaid.text shouldBe "0"
        blank.tenure.text shouldBe ""
        blank.scheduleShown shouldBe true
    }

    // --- changes

    @Test
    fun `each change sets its own field and clears that field's error`() {
        val errored =
            blank.copy(
                lender = FieldState("", FieldError.Required),
                name = FieldState("", FieldError.Required),
                emiAmount = FieldState("", FieldError.Required),
                tenure = FieldState("", FieldError.Required),
                emisPaid = FieldState("", FieldError.Required),
                principal = FieldState("", FieldError.Required),
                rate = FieldState("", FieldError.Required),
                fragment = FieldState("", FieldError.Required),
                accountError = FieldError.Required,
            )

        val after =
            errored.all(
                LoanEditChange.Lender("L"),
                LoanEditChange.Name("N"),
                LoanEditChange.EmiAmount("5"),
                LoanEditChange.Tenure("12"),
                LoanEditChange.EmisPaid("1"),
                LoanEditChange.Principal("900"),
                LoanEditChange.Rate("8.5"),
                LoanEditChange.Fragment("1234"),
                LoanEditChange.PaysFrom(card),
                LoanEditChange.Mode(RuleMode.AUTO),
            )

        after.lender shouldBe FieldState("L")
        after.name shouldBe FieldState("N")
        after.emiAmount shouldBe FieldState("5")
        after.tenure shouldBe FieldState("12")
        after.emisPaid shouldBe FieldState("1")
        after.principal shouldBe FieldState("900")
        after.rate shouldBe FieldState("8.5")
        after.fragment shouldBe FieldState("1234")
        after.accountId shouldBe card
        after.accountError shouldBe null
        after.mode shouldBe RuleMode.AUTO
    }

    @Test
    fun `every change clears the save-failed message`() {
        blank.copy(saveFailed = true).after(LoanEditChange.Lender("x")).saveFailed shouldBe false
        blank.copy(saveFailed = true).after(LoanEditChange.Track(false)).saveFailed shouldBe false
    }

    @Test
    fun `switching tracking off keeps the chosen account and drops its error`() {
        val off = valid.copy(accountError = FieldError.Unavailable).after(LoanEditChange.Track(false))

        off.tracking shouldBe false
        off.accountId shouldBe bank
        off.accountError shouldBe null
        off.after(LoanEditChange.Track(true)).accountId shouldBe bank
    }

    @Test
    fun `picking a first EMI date drops a stale Set how many EMIs were already paid but no other error`() {
        val stale = blank.copy(emisPaid = FieldState("0", FieldError.SetEmisPaid))
        stale.after(LoanEditChange.FirstEmi(today)).emisPaid.error shouldBe null

        val other = blank.copy(emisPaid = FieldState("999", FieldError.OutOfRange(0, 239)))
        other.after(LoanEditChange.FirstEmi(today)).emisPaid.error shouldBe FieldError.OutOfRange(0, 239)
    }

    @Test
    fun `an edit ignores the first EMI date, EMIs already paid and the tracking switch`() {
        val after =
            editing.all(
                LoanEditChange.FirstEmi(LocalDate.of(2020, 1, 1)),
                LoanEditChange.EmisPaid("5"),
                LoanEditChange.Track(false),
            )

        after.firstEmiOn shouldBe LocalDate.of(2023, 1, 5)
        after.emisPaid.text shouldBe "36"
        after.tracking shouldBe true
    }

    @Test
    fun `an edit still changes every other field including the schedule's account and mode`() {
        val after =
            editing.all(
                LoanEditChange.Lender("SBI"),
                LoanEditChange.EmiAmount("30,000"),
                LoanEditChange.Tenure("228"),
                LoanEditChange.PaysFrom(card),
                LoanEditChange.Mode(RuleMode.AUTO),
            )

        after.lender.text shouldBe "SBI"
        after.emiAmount.text shouldBe "30,000"
        after.tenure.text shouldBe "228"
        after.accountId shouldBe card
        after.mode shouldBe RuleMode.AUTO
    }

    @Test
    fun `an edit of a loan with no schedule shows no schedule section and ignores its fields`() {
        val none = editing.copy(tracking = false, accountId = null)

        none.scheduleShown shouldBe false
        val after =
            none.all(
                LoanEditChange.PaysFrom(card),
                LoanEditChange.Mode(RuleMode.AUTO),
                LoanEditChange.Track(true),
            )
        after.accountId shouldBe null
        after.mode shouldBe RuleMode.CONFIRM
        after.tracking shouldBe false
    }

    // --- schedule mode: giving an existing loan a schedule (F6c)

    /** The loan of [editing] opened to add its schedule: 36 paid, 3 linked EMIs, no account chosen yet. */
    private val scheduling =
        editing.copy(scheduleMode = true, linkedEmis = 3, accountId = null)

    @Test
    fun `a loan opened for its schedule shows the section, on, and cannot turn it off`() {
        scheduling.scheduleShown shouldBe true
        scheduling.tracking shouldBe true
        scheduling.after(LoanEditChange.Track(false)).tracking shouldBe true
    }

    @Test
    fun `a loan opened for its schedule keeps every field of the loan as it is and takes the account and mode`() {
        val after =
            scheduling.all(
                LoanEditChange.Lender("SBI"),
                LoanEditChange.Name("Other"),
                LoanEditChange.EmiAmount("30,000"),
                LoanEditChange.Tenure("228"),
                LoanEditChange.Principal("9"),
                LoanEditChange.Rate("1"),
                LoanEditChange.Fragment("9999"),
                LoanEditChange.FirstEmi(LocalDate.of(2020, 1, 1)),
                LoanEditChange.EmisPaid("5"),
                LoanEditChange.PaysFrom(card),
                LoanEditChange.Mode(RuleMode.AUTO),
            )

        after.copy(accountId = null, mode = RuleMode.CONFIRM) shouldBe scheduling
        after.accountId shouldBe card
        after.mode shouldBe RuleMode.AUTO
    }

    @Test
    fun `a loan opened for its schedule needs the account and then sends it with the mode`() {
        scheduling.validated().state.accountError shouldBe FieldError.Required
        scheduling.validated().values shouldBe null

        val values = scheduling.all(LoanEditChange.PaysFrom(card), LoanEditChange.Mode(RuleMode.AUTO)).validated().v

        values.schedule?.accountId shouldBe card
        values.schedule?.mode shouldBe RuleMode.AUTO
    }

    @Test
    fun `the first EMI to track is too long ago once linked EMIs are counted, and not before`() {
        // 36 paid, first EMI 5 Jan 2023: 36 starts 5 Jan 2026, within a year of 8 Dec 2026. 366 days back is the limit.
        val atLimit = scheduling.copy(emisPaid = FieldState("36"), linkedEmis = 0)
        atLimit.startsTooLongAgo(today) shouldBe false
        atLimit.scheduleTooOld shouldBe false

        // 24 paid and 3 linked starts 5 Apr 2025.
        val old = scheduling.copy(emisPaid = FieldState("24"), linkedEmis = 3)
        old.startsTooLongAgo(today) shouldBe true
        old.scheduleTooOld shouldBe true

        // The same 24 with 12 linked EMIs starts 5 Jan 2026: the linked EMIs are what bring it back in range.
        old.copy(linkedEmis = 12).scheduleTooOld shouldBe false
    }

    @Test
    fun `the schedule is never too old on a form that is not for a schedule`() {
        val old = scheduling.copy(emisPaid = FieldState("0"), linkedEmis = 0)
        old.scheduleTooOld shouldBe true
        old.copy(scheduleMode = false).scheduleTooOld shouldBe false
        old.copy(today = null).scheduleTooOld shouldBe false
    }

    @Test
    fun `an invalid range for a late schedule that starts too long ago is the form's own message, not on EMIs paid`() {
        val old = scheduling.copy(emisPaid = FieldState("24"), linkedEmis = 3, saving = true)

        val shown = old.refusedBy(LedgerError.InvalidRange(), today)

        shown shouldBe old.copy(saving = false)
        shown?.emisPaid?.error shouldBe null
    }

    @Test
    fun `an invalid range for a schedule that starts in range is not this form's to word`() {
        scheduling.refusedBy(LedgerError.InvalidRange(), today) shouldBe null
    }

    @Test
    fun `an account that cannot be used lands on Pays from when giving a loan a schedule`() {
        scheduling.refusedBy(LedgerError.Archived("account"), today)?.accountError shouldBe FieldError.Unavailable
    }

    // --- validation: the whole form

    @Test
    fun `a valid form gives a draft with what was typed, trimmed`() {
        val verdict =
            valid
                .all(
                    LoanEditChange.Lender("  HDFC Bank  "),
                    LoanEditChange.Name(" Home loan "),
                    LoanEditChange.Tenure("240"),
                    LoanEditChange.EmisPaid("36"),
                    LoanEditChange.Principal("30,00,000"),
                    LoanEditChange.Rate("8.55"),
                    LoanEditChange.Fragment(" 1234 "),
                    LoanEditChange.Mode(RuleMode.AUTO),
                ).validated()

        val draft = verdict.v.toDraft()
        draft.lender shouldBe "HDFC Bank"
        draft.name shouldBe "Home loan"
        draft.emiAmount shouldBe Paise(2_500_000)
        draft.firstEmiDate shouldBe LocalDate.of(2023, 1, 5)
        draft.tenureMonths shouldBe 240
        draft.emisBeforeTracking shouldBe 36
        draft.principal shouldBe Paise(300_000_000)
        draft.interestRateBps shouldBe 855
        draft.accountFragment shouldBe "1234"
        verdict.v.schedule?.accountId shouldBe bank
        verdict.v.schedule?.mode shouldBe RuleMode.AUTO
    }

    @Test
    fun `the optional fields left blank are none, with no error`() {
        val verdict = valid.validated()

        val draft = verdict.v.toDraft()
        draft.name shouldBe null
        draft.tenureMonths shouldBe null
        draft.principal shouldBe null
        draft.interestRateBps shouldBe null
        draft.accountFragment shouldBe null
        draft.emisBeforeTracking shouldBe 0
        verdict.state.name.error shouldBe null
        verdict.state.tenure.error shouldBe null
        verdict.state.principal.error shouldBe null
        verdict.state.rate.error shouldBe null
        verdict.state.fragment.error shouldBe null
    }

    @Test
    fun `an empty form shows every required error at once`() {
        val state = blank.validated().state

        state.lender.error shouldBe FieldError.Required
        state.emiAmount.error shouldBe FieldError.Required
        state.accountError shouldBe FieldError.Required
        blank.validated().values shouldBe null
    }

    @Test
    fun `the text is never altered by validation`() {
        val state = valid.all(LoanEditChange.Lender("  HDFC  "), LoanEditChange.Rate(" 8.555 ")).validated().state

        state.lender.text shouldBe "  HDFC  "
        state.rate.text shouldBe " 8.555 "
    }

    // --- validation: the fields

    @Test
    fun `the lender is required and at most 100 characters`() {
        valid
            .after(LoanEditChange.Lender("  "))
            .validated()
            .state.lender.error shouldBe FieldError.Required
        valid
            .after(LoanEditChange.Lender("x".repeat(100)))
            .validated()
            .state.lender.error shouldBe null
        valid
            .after(LoanEditChange.Lender("x".repeat(101)))
            .validated()
            .state.lender.error shouldBe
            FieldError.TooLong(100)
        valid
            .after(LoanEditChange.Name("x".repeat(101)))
            .validated()
            .state.name.error shouldBe FieldError.TooLong(100)
    }

    @Test
    fun `the EMI amount must be a positive amount`() {
        valid
            .after(LoanEditChange.EmiAmount(""))
            .validated()
            .state.emiAmount.error shouldBe FieldError.Required
        valid
            .after(LoanEditChange.EmiAmount("0"))
            .validated()
            .state.emiAmount.error shouldBe FieldError.InvalidAmount
        valid
            .after(LoanEditChange.EmiAmount("abc"))
            .validated()
            .state.emiAmount.error shouldBe FieldError.InvalidAmount
        valid
            .after(LoanEditChange.EmiAmount("-5"))
            .validated()
            .state.emiAmount.error shouldBe FieldError.InvalidAmount
    }

    @Test
    fun `the principal is optional but must be a positive amount when typed`() {
        valid
            .after(LoanEditChange.Principal("0"))
            .validated()
            .state.principal.error shouldBe FieldError.InvalidAmount
        valid
            .after(LoanEditChange.Principal("lots"))
            .validated()
            .state.principal.error shouldBe
            FieldError.InvalidAmount
        valid
            .after(LoanEditChange.Principal("1"))
            .validated()
            .state.principal.error shouldBe null
    }

    @Test
    fun `the tenure is 1 to 600 months, at the edges`() {
        for ((text, accepted) in listOf(
            "0" to false,
            "1" to true,
            "600" to true,
            "601" to false,
            "12a" to false,
            "-1" to false,
            "٣" to false,
        )) {
            val state = valid.after(LoanEditChange.Tenure(text)).validated().state
            state.tenure.error shouldBe if (accepted) null else FieldError.OutOfRange(1, 600)
        }
    }

    @Test
    fun `EMIs already paid are 0 up to one fewer than the tenure, at the edges`() {
        val tenured = valid.after(LoanEditChange.Tenure("240"))
        tenured
            .after(LoanEditChange.EmisPaid("239"))
            .validated()
            .state.emisPaid.error shouldBe null
        tenured
            .after(LoanEditChange.EmisPaid("240"))
            .validated()
            .state.emisPaid.error shouldBe
            FieldError.OutOfRange(0, 239)
        tenured
            .after(LoanEditChange.EmisPaid("0"))
            .validated()
            .state.emisPaid.error shouldBe null
        tenured
            .after(LoanEditChange.EmisPaid(""))
            .validated()
            .state.emisPaid.error shouldBe FieldError.Required
        tenured
            .after(LoanEditChange.EmisPaid("2x"))
            .validated()
            .state.emisPaid.error shouldBe
            FieldError.OutOfRange(0, 239)
        tenured
            .after(LoanEditChange.EmisPaid("-1"))
            .validated()
            .state.emisPaid.error shouldBe
            FieldError.OutOfRange(0, 239)
    }

    @Test
    fun `a one month tenure leaves room for none paid only`() {
        val one = valid.after(LoanEditChange.Tenure("1"))
        one
            .after(LoanEditChange.EmisPaid("0"))
            .validated()
            .state.emisPaid.error shouldBe null
        one
            .after(LoanEditChange.EmisPaid("1"))
            .validated()
            .state.emisPaid.error shouldBe FieldError.OutOfRange(0, 0)
    }

    @Test
    fun `with no tenure EMIs already paid are 0 to 600`() {
        valid
            .after(LoanEditChange.EmisPaid("600"))
            .validated()
            .state.emisPaid.error shouldBe null
        valid
            .after(LoanEditChange.EmisPaid("601"))
            .validated()
            .state.emisPaid.error shouldBe
            FieldError.OutOfRange(0, 600)
    }

    @Test
    fun `a tenure that is not valid leaves EMIs already paid judged against 0 to 600`() {
        val bad = valid.all(LoanEditChange.Tenure("601"), LoanEditChange.EmisPaid("300")).validated().state
        bad.tenure.error shouldBe FieldError.OutOfRange(1, 600)
        bad.emisPaid.error shouldBe null
    }

    @Test
    fun `the rate refuses a third decimal, a rupee sign and a comma and accepts zero`() {
        for (text in listOf("8.555", "₹8", "1,5", "-1", "100.01", "abc", "8%")) {
            valid
                .after(LoanEditChange.Rate(text))
                .validated()
                .state.rate.error shouldBe FieldError.InvalidRate
        }
        for ((text, bps) in listOf("0" to 0, "8.55" to 855, "8.5" to 850, "100" to 10_000)) {
            val verdict = valid.after(LoanEditChange.Rate(text)).validated()
            verdict.state.rate.error shouldBe null
            verdict.v.edit.interestRateBps shouldBe bps
        }
    }

    @Test
    fun `the loan account fragment is exactly four ASCII digits`() {
        for (text in listOf("12a4", "123", "12345", "١٢٣٤", "12 34")) {
            valid
                .after(LoanEditChange.Fragment(text))
                .validated()
                .state.fragment.error shouldBe
                FieldError.InvalidLastFour
        }
        valid
            .after(LoanEditChange.Fragment("0042"))
            .validated()
            .v.edit.accountFragment shouldBe "0042"
    }

    // --- validation: the schedule

    @Test
    fun `tracking needs an account, and no tracking needs none and gives no schedule`() {
        val noAccount = valid.copy(accountId = null)
        noAccount.validated().state.accountError shouldBe FieldError.Required
        noAccount.validated().values shouldBe null

        val off = noAccount.after(LoanEditChange.Track(false)).validated()
        off.state.accountError shouldBe null
        off.v.schedule shouldBe null
    }

    @Test
    fun `an edit of a loan with a schedule needs its account too and sends its account and mode`() {
        editing
            .copy(accountId = null)
            .validated()
            .state.accountError shouldBe FieldError.Required
        editing
            .after(LoanEditChange.Mode(RuleMode.AUTO))
            .validated()
            .v.schedule
            ?.mode shouldBe RuleMode.AUTO
    }

    @Test
    fun `an edit of a loan with no schedule sends none and asks for no account`() {
        val verdict = editing.copy(tracking = false, accountId = null).validated()

        verdict.state.accountError shouldBe null
        verdict.v.schedule shouldBe null
    }

    // --- validation: an edit

    @Test
    fun `an edit judges the tenure against the EMIs already paid, which it does not recheck`() {
        // 36 paid: the tenure must be at least 37 (the paid count is a fact, not a field).
        editing
            .after(LoanEditChange.Tenure("36"))
            .validated()
            .state.tenure.error shouldBe
            FieldError.OutOfRange(37, 600)
        editing
            .after(LoanEditChange.Tenure("37"))
            .validated()
            .state.tenure.error shouldBe null
        editing
            .after(LoanEditChange.Tenure("601"))
            .validated()
            .state.tenure.error shouldBe
            FieldError.OutOfRange(37, 600)
        editing
            .after(LoanEditChange.Tenure(""))
            .validated()
            .state.tenure.error shouldBe null
        editing
            .validated()
            .state.emisPaid.error shouldBe null
    }

    @Test
    fun `an edit of a loan whose schedule starts after more EMIs than were paid before needs a tenure above them`() {
        // 36 paid before tracking and 3 EMIs linked when the schedule was added: it starts after 39, so a tenure of
        // 39 or less would leave it no EMI (core refuses it); the form asks for 40 to 600 instead.
        val late = editing.copy(scheduleStartsAfter = 39)

        late
            .after(LoanEditChange.Tenure("38"))
            .validated()
            .state.tenure.error shouldBe FieldError.OutOfRange(40, 600)
        late
            .after(LoanEditChange.Tenure("39"))
            .validated()
            .state.tenure.error shouldBe FieldError.OutOfRange(40, 600)
        late
            .after(LoanEditChange.Tenure("40"))
            .validated()
            .state.tenure.error shouldBe null
        late
            .after(LoanEditChange.Tenure(""))
            .validated()
            .state.tenure.error shouldBe null
    }

    @Test
    fun `a loan with no schedule is only held to the EMIs paid before tracking`() {
        editing
            .copy(tracking = false, scheduleStartsAfter = 0)
            .after(LoanEditChange.Tenure("37"))
            .validated()
            .state.tenure.error shouldBe null
    }

    @Test
    fun `an edit sends the edit fields only and keeps the loan's own first EMI and paid count`() {
        val values = editing.after(LoanEditChange.EmiAmount("30,000")).validated().v

        values.edit.emiAmount shouldBe Paise(3_000_000)
        values.firstEmiOn shouldBe LocalDate.of(2023, 1, 5)
        values.emisPaid shouldBe 36
    }

    // --- refusals from core

    @Test
    fun `a blank lender or a too long name from core lands on the field at fault`() {
        valid.refusedBy(LedgerError.BlankName(), today)?.lender?.error shouldBe FieldError.Required
        valid
            .after(LoanEditChange.Lender("x".repeat(101)))
            .refusedBy(LedgerError.NameTooLong(100), today)
            ?.lender
            ?.error shouldBe FieldError.TooLong(100)
        valid
            .after(LoanEditChange.Name("x".repeat(101)))
            .refusedBy(LedgerError.NameTooLong(100), today)
            ?.name
            ?.error shouldBe FieldError.TooLong(100)
    }

    @Test
    fun `a fragment or an amount refused by core lands on its field`() {
        valid.refusedBy(LedgerError.InvalidMaskedIdentifier(), today)?.fragment?.error shouldBe
            FieldError.InvalidLastFour
        valid.refusedBy(LedgerError.AmountNotPositive(), today)?.emiAmount?.error shouldBe FieldError.InvalidAmount
        valid.refusedBy(LedgerError.AmountTooLarge(Paise(1)), today)?.emiAmount?.error shouldBe FieldError.InvalidAmount
        // The EMI amount is fine, so the principal is what core refused.
        valid
            .after(LoanEditChange.Principal("0"))
            .refusedBy(LedgerError.AmountNotPositive(), today)
            ?.principal
            ?.error shouldBe FieldError.InvalidAmount
    }

    @Test
    fun `an account that cannot be used lands on Pays from, and a record that is not an account lands nowhere`() {
        for (refusal in listOf(
            LedgerError.NotFound("account"),
            LedgerError.Deleted("account"),
            LedgerError.Archived("account"),
        )) {
            valid.refusedBy(refusal, today)?.accountError shouldBe FieldError.Unavailable
        }
        valid.refusedBy(LedgerError.NotFound("loan"), today) shouldBe null
        valid.refusedBy(LedgerError.Deleted("loan"), today) shouldBe null
        valid.refusedBy(LedgerError.Archived("category"), today) shouldBe null
    }

    @Test
    fun `a refusal ends the saving`() {
        valid.copy(saving = true).refusedBy(LedgerError.Archived("account"), today)?.saving shouldBe false
    }

    @Test
    fun `an invalid range on a new loan whose first unpaid EMI is over 366 days back says to set EMIs already paid`() {
        // First EMI 5 Jan 2023 with 24 paid: the schedule would start 5 Jan 2025, almost two years back.
        val old = valid.after(LoanEditChange.EmisPaid("24")).after(LoanEditChange.Tenure("240"))

        val shown = old.refusedBy(LedgerError.InvalidRange(), today)

        shown?.emisPaid?.error shouldBe FieldError.SetEmisPaid
        shown?.firstEmiOn shouldBe LocalDate.of(2023, 1, 5)
    }

    @Test
    fun `366 days back is not too old and 367 is, measured as core measures it`() {
        // With none paid the schedule starts on the first EMI's own date; core refuses a start before today - 366.
        val at366 = valid.all(LoanEditChange.FirstEmi(today.minusDays(366)), LoanEditChange.EmisPaid("0"))
        val at367 = valid.all(LoanEditChange.FirstEmi(today.minusDays(367)), LoanEditChange.EmisPaid("0"))

        at366.refusedBy(LedgerError.InvalidRange(), today) shouldBe null
        at367.refusedBy(LedgerError.InvalidRange(), today)?.emisPaid?.error shouldBe FieldError.SetEmisPaid
    }

    @Test
    fun `an invalid range that is not a start too far back does not say to set EMIs already paid`() {
        // A recent start: the refusal is one of the other meanings (a live rule exists, the loan is closed, a year
        // outside core's range), and none of them is fixed by the EMIs already paid.
        val recent = valid.all(LoanEditChange.FirstEmi(LocalDate.of(2026, 6, 5)), LoanEditChange.EmisPaid("0"))

        recent.refusedBy(LedgerError.InvalidRange(), today) shouldBe null
    }

    @Test
    fun `an invalid range on an edit never says to set EMIs already paid`() {
        // The paid count is a fact on an edit, so even an old start is not the user's to fix there.
        val old = editing.copy(firstEmiOn = LocalDate.of(2020, 1, 5), emisPaid = FieldState("0"))

        old.refusedBy(LedgerError.InvalidRange(), today) shouldBe null
    }

    @Test
    fun `an invalid range with tracking off is not about the schedule`() {
        val off = valid.all(LoanEditChange.EmisPaid("0")).after(LoanEditChange.Track(false))

        off.refusedBy(LedgerError.InvalidRange(), today) shouldBe null
    }

    @Test
    fun `rules the form cannot reach are not shown by it`() {
        valid.refusedBy(LedgerError.ManagedByLoan(), today) shouldBe null
        valid.refusedBy(LedgerError.SameAccount(), today) shouldBe null
    }

    @Test
    fun `a purchase linked, made a contribution or an income meanwhile is the purchase refusal and ends saving`() {
        val saving = valid.copy(saving = true)

        saving.refusedBy(LedgerError.LoanLinked(), today) shouldBe
            valid.copy(saving = false, purchaseRefusal = R.string.error_loan_linked)
        saving.refusedBy(LedgerError.NotLinkable(), today) shouldBe
            valid.copy(saving = false, purchaseRefusal = R.string.error_not_linkable)
        saving.refusedBy(LedgerError.GoalLinked(), today) shouldBe
            valid.copy(saving = false, purchaseRefusal = R.string.error_goal_linked)
    }
}
