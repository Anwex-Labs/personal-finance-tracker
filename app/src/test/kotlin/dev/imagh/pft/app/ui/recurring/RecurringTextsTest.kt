package dev.imagh.pft.app.ui.recurring

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.imagh.pft.recurring.ProblemState
import dev.imagh.pft.recurring.RuleKind
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.TemplateRecord
import dev.imagh.pft.recurring.schedule.Frequency
import io.kotest.matchers.shouldBe
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.util.Locale

/**
 * The real words of the Recurring screen ([recurringTexts] over the app's string resources, slice E E4b): the
 * plural of "every", the date formats, the chips and the reason of a blocked date. [RecurringRowMapperTest] proves
 * the mapper puts the right pieces together with stand-in words; this proves the pieces read as the plan words them.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RecurringTextsTest {
    private val texts =
        recurringTexts(
            ApplicationProvider.getApplicationContext<Context>().resources,
            Locale.forLanguageTag("en-IN"),
        )
    private val today = LocalDate.of(2026, 12, 8)

    @Test
    fun `every agrees with its count for each frequency`() {
        texts.schedule.every(Frequency.MONTHLY, 1) shouldBe "Every month"
        texts.schedule.every(Frequency.WEEKLY, 2) shouldBe "Every 2 weeks"
        texts.schedule.every(Frequency.MONTHLY, 3) shouldBe "Every 3 months"
        texts.schedule.every(Frequency.DAILY, 1) shouldBe "Every day"
        texts.schedule.every(Frequency.YEARLY, 5) shouldBe "Every 5 years"
    }

    @Test
    fun `dates read day then month, with the year only when it is not this year`() {
        texts.schedule.date(LocalDate.of(2026, 12, 1), today) shouldBe "1 Dec"
        texts.schedule.date(LocalDate.of(2027, 1, 1), today) shouldBe "1 Jan 2027"
        texts.schedule.due("1 Dec") shouldBe "Due 1 Dec"
        texts.schedule.next("1 Jan") shouldBe "next 1 Jan"
    }

    @Test
    fun `the chips and status words are the plan's`() {
        texts.status.overdue shouldBe "Overdue"
        texts.status.today shouldBe "Today"
        texts.status.kind(RuleKind.SUBSCRIPTION) shouldBe "Subscription"
        texts.status.kind(RuleKind.EMI) shouldBe "EMI"
        texts.status.kind(RuleKind.RECURRING) shouldBe null
        texts.status.pausedSince("3 Nov") shouldBe "Paused since 3 Nov"
        texts.status.cancelled shouldBe "Cancelled"
        texts.schedule.mode(RuleMode.AUTO) shouldBe "adds automatically"
        texts.schedule.mode(RuleMode.CONFIRM) shouldBe "asks you"
        texts.activeCount(4) shouldBe "4 active"
    }

    @Test
    fun `a blocked date gives its reason in words`() {
        val message =
            RecurringRowMapper.blockedMessage(
                setOf(
                    BlockedReason(TemplateRecord.CATEGORY, ProblemState.DELETED),
                    BlockedReason(TemplateRecord.ACCOUNT, ProblemState.ARCHIVED),
                ),
                texts,
            )

        message shouldBe "Couldn't add automatically: the account is archived; the category was deleted"
    }
}
