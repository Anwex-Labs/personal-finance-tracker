package dev.imagh.pft.app.ui.recurring

import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.schedule.Frequency
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.LocalDate

/**
 * The recurring form's preview line (slice E E4c, plan ED17): the next date and how many dates save will write
 * straight away, worked out by the occurrence engine from what is typed so a backlog is never a surprise. Today is
 * 8 Dec 2026.
 */
class RecurringEditPreviewTest {
    private val today = LocalDate.of(2026, 12, 8)
    private val form = RecurringEditUiState(loaded = true, today = today, startsOn = today)

    private fun RecurringEditUiState.all(vararg changes: RecurringEditChange) =
        changes.fold(this) { state, change -> state.after(change) }

    private fun RecurringEditUiState.counted(text: String) =
        all(RecurringEditChange.Ends(RecurringEnds.AFTER_COUNT), RecurringEditChange.Count(text))

    private fun RecurringEditUiState.endingOn(date: LocalDate) =
        all(RecurringEditChange.Ends(RecurringEnds.ON_DATE), RecurringEditChange.EndsOn(date))

    private fun preview(
        next: LocalDate?,
        dueNow: Int,
        mode: RuleMode = RuleMode.CONFIRM,
    ) = SchedulePreview(next, dueNow, mode)

    private fun starting(date: LocalDate) = form.after(RecurringEditChange.Starts(date))

    @Test
    fun `a first date in the future is the next date and nothing is due now`() {
        val preview = starting(LocalDate.of(2027, 1, 1)).preview()
        preview shouldBe preview(LocalDate.of(2027, 1, 1), 0)
    }

    @Test
    fun `a first date of today is due now and the next date is the following one`() {
        form.preview() shouldBe preview(LocalDate.of(2027, 1, 8), 1)
    }

    @Test
    fun `a backlog counts every date up to and including today, as catch-up will write them`() {
        // 8 Oct, 8 Nov and 8 Dec.
        starting(LocalDate.of(2026, 10, 8)).preview() shouldBe preview(LocalDate.of(2027, 1, 8), 3)
        // 20 Nov only; 20 Dec is next.
        starting(LocalDate.of(2026, 11, 20)).preview() shouldBe preview(LocalDate.of(2026, 12, 20), 1)
    }

    @Test
    fun `the mode decides what happens to the backlog and is carried as chosen`() {
        val auto = starting(LocalDate.of(2026, 11, 20)).after(RecurringEditChange.Mode(RuleMode.AUTO))
        auto.preview() shouldBe preview(LocalDate.of(2026, 12, 20), 1, RuleMode.AUTO)
    }

    @Test
    fun `a count or an end date stops the dates, so the next date can be none`() {
        starting(LocalDate.of(2026, 10, 8)).counted("2").preview() shouldBe preview(null, 2)
        starting(LocalDate.of(2026, 10, 8)).endingOn(LocalDate.of(2026, 11, 8)).preview() shouldBe preview(null, 2)
    }

    @Test
    fun `every and the unit are used, so weekly every 2 weeks counts fortnights`() {
        val every = RecurringEditChange.Every("2")
        val fortnightly =
            starting(
                LocalDate.of(2026, 11, 10),
            ).all(every, RecurringEditChange.EveryUnit(Frequency.WEEKLY))
        // 10 Nov, 24 Nov and 8 Dec; 22 Dec is next.
        fortnightly.preview() shouldBe preview(LocalDate.of(2026, 12, 22), 3)
    }

    @Test
    fun `the oldest first date core takes is previewed and one day older is not`() {
        val oldest = starting(today.minusDays(366)).after(RecurringEditChange.EveryUnit(Frequency.DAILY))
        oldest.preview()?.dueNow shouldBe 367
        starting(today.minusDays(367)).after(RecurringEditChange.EveryUnit(Frequency.DAILY)).preview() shouldBe null
    }

    @Test
    fun `there is no preview while the schedule is not valid or the form is not loaded`() {
        form.after(RecurringEditChange.Every("0")).preview() shouldBe null
        form.after(RecurringEditChange.Every("")).preview() shouldBe null
        form.counted("0").preview() shouldBe null
        form.counted("").preview() shouldBe null
        form.endingOn(today.minusDays(1)).preview() shouldBe null
        RecurringEditUiState().preview() shouldBe null
    }

    @Test
    fun `an edit shows the next date only, because its backlog was handled when it was created`() {
        val editing = starting(LocalDate.of(2026, 10, 8)).copy(editing = true)
        editing.preview() shouldBe preview(LocalDate.of(2027, 1, 8), 0)
    }
}
