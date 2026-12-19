package dev.imagh.pft.app.ui.loans

import dev.imagh.pft.app.ui.common.FieldState
import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.recurring.RuleMode
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.LocalDate

/**
 * The loan form's schedule preview (slice F6b, plan FD13): "First EMI to track: 5 Jan 2026" and how many past EMIs
 * wait. Pure: the form is built by hand and "today" is 8 Dec 2026. That it agrees with what saving really writes and
 * catch-up really creates is `LoanEditViewModelTest`'s.
 */
class LoanSchedulePreviewTest {
    private val today = LocalDate.of(2026, 12, 8)

    private fun form(
        first: LocalDate,
        paid: String = "0",
        tenure: String = "",
        mode: RuleMode = RuleMode.CONFIRM,
    ) = LoanEditUiState(
        loaded = true,
        today = today,
        firstEmiOn = first,
        emisPaid = FieldState(paid),
        tenure = FieldState(tenure),
        accountId = AccountId("bank"),
        mode = mode,
    )

    @Test
    fun `the first EMI to track is the first not yet paid and the EMIs due since then wait`() {
        // 5 Jan 2023 with 36 paid: the next EMI is 5 Jan 2026; 5 Jan to 5 Dec 2026 is twelve dates.
        val preview = form(LocalDate.of(2023, 1, 5), paid = "36", tenure = "240").preview()

        preview?.firstTracked shouldBe LocalDate.of(2026, 1, 5)
        preview?.pastDue shouldBe 12
        preview?.mode shouldBe RuleMode.CONFIRM
    }

    @Test
    fun `a first EMI still ahead has no past EMIs`() {
        val preview = form(LocalDate.of(2027, 1, 5)).preview()

        preview?.firstTracked shouldBe LocalDate.of(2027, 1, 5)
        preview?.pastDue shouldBe 0
    }

    @Test
    fun `an EMI due today counts as due`() {
        form(today).preview()?.pastDue shouldBe 1
    }

    @Test
    fun `the tenure caps the EMIs counted, as the rule's count does`() {
        // Three EMIs in all, none paid, first on 5 Jan 2026: only three dates ever exist.
        form(LocalDate.of(2026, 1, 5), tenure = "3").preview()?.pastDue shouldBe 3
        // 238 of 240 paid: two EMIs are left, both already due.
        form(LocalDate.of(2006, 11, 5), paid = "238", tenure = "240").preview()?.pastDue shouldBe 2
    }

    @Test
    fun `the first EMI on the 31st that lands in a short month starts there and keeps its day`() {
        // 31 Oct 2025 with 4 paid starts 28 Feb 2026 (February is short) then 31 Mar, 30 Apr, ...: ten dates by 8 Dec.
        val preview = form(LocalDate.of(2025, 10, 31), paid = "4").preview()

        preview?.firstTracked shouldBe LocalDate.of(2026, 2, 28)
        preview?.pastDue shouldBe 10
    }

    @Test
    fun `a clamped start keeps the first EMI's day, so a date the 28th would have passed is not yet due`() {
        // On 29 Nov the 31st-day dates are due up to 31 Oct (nine, from 28 Feb); a drift to the 28th would add 28 Nov.
        val onTheDay = form(LocalDate.of(2025, 10, 31), paid = "4").copy(today = LocalDate.of(2026, 11, 29))

        onTheDay.preview()?.pastDue shouldBe 9
    }

    @Test
    fun `the mode is carried so the screen can say wait or added`() {
        form(LocalDate.of(2026, 11, 5), mode = RuleMode.AUTO).preview()?.mode shouldBe RuleMode.AUTO
    }

    @Test
    fun `no preview while there is nothing true to say`() {
        val ok = form(LocalDate.of(2026, 1, 5))
        ok.preview()?.firstTracked shouldBe LocalDate.of(2026, 1, 5)
        ok.copy(tracking = false).preview() shouldBe null
        ok.copy(loaded = false).preview() shouldBe null
        ok.copy(firstEmiOn = null).preview() shouldBe null
        ok.copy(today = null).preview() shouldBe null
        ok.copy(editing = true).preview() shouldBe null
        ok.copy(emisPaid = FieldState("")).preview() shouldBe null
        ok.copy(emisPaid = FieldState("2x")).preview() shouldBe null
        ok.copy(tenure = FieldState("601")).preview() shouldBe null
        ok.copy(tenure = FieldState("12x")).preview() shouldBe null
    }

    @Test
    fun `no preview when the EMIs already paid are not fewer than the tenure, and one fewer gets one`() {
        form(LocalDate.of(2026, 1, 5), paid = "12", tenure = "12").preview() shouldBe null
        val last = form(LocalDate.of(2026, 1, 5), paid = "11", tenure = "12").preview()
        last?.firstTracked shouldBe LocalDate.of(2026, 12, 5)
        last?.pastDue shouldBe 1
    }

    @Test
    fun `no preview when the first unpaid EMI is more than 366 days back, and one at 366 gets one`() {
        form(today.minusDays(367)).preview() shouldBe null
        form(today.minusDays(366)).preview()?.firstTracked shouldBe today.minusDays(366)
    }
}
