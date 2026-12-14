package dev.imagh.pft.app.ui.recurring

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.imagh.pft.app.ui.common.MomentWords
import dev.imagh.pft.recurring.RuleMode
import io.kotest.matchers.shouldBe
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.util.Locale

/**
 * The real words of a rule's history ([buildRecurringHistoryTexts] over the app's string resources, slice E E4e): the
 * titles, labels, values and phrases. [RecurringHistoryMapperTest] proves the mapper puts the pieces together with
 * stand-in words; this proves the pieces read as the plan words them, in the plural too.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RecurringHistoryTextsTest {
    private val moment = MomentWords(date = { "d" }, time = { "t" }, byline = { user, device -> "$user/$device" })
    private val texts =
        buildRecurringHistoryTexts(ApplicationProvider.getApplicationContext<Context>().resources, Locale.US, moment)

    @Test
    fun `the titles are the shared ones and the status ones`() {
        texts.titles.created shouldBe "Created"
        texts.titles.edited shouldBe "Edited"
        texts.titles.deleted shouldBe "Deleted"
        texts.titles.restored shouldBe "Restored"
        texts.titles.status.paused shouldBe "Paused"
        texts.titles.status.cancelled shouldBe "Cancelled"
        texts.titles.status.resumed shouldBe "Resumed"
    }

    @Test
    fun `a resume that skipped dates counts them with the right plural`() {
        texts.titles.status.resumedSkipping(1) shouldBe "Resumed · 1 date skipped"
        texts.titles.status.resumedSkipping(2) shouldBe "Resumed · 2 dates skipped"
    }

    @Test
    fun `the labels are the form's words`() {
        texts.labels.name shouldBe "Name"
        texts.labels.amount shouldBe "Amount"
        texts.labels.account shouldBe "Account"
        texts.labels.toAccount shouldBe "To account"
        texts.labels.category shouldBe "Category"
        texts.labels.other.tags shouldBe "Tags"
        texts.labels.other.endsOn shouldBe "Ends on"
        texts.labels.other.dateCount shouldBe "Number of times"
        texts.labels.other.mode shouldBe "When due"
        texts.labels.other.status shouldBe "Status"
    }

    @Test
    fun `a value reads as a word, a day without its year and an end date with it`() {
        texts.values.unknown shouldBe "unknown"
        texts.values.none shouldBe "none"
        texts.values.mode(RuleMode.CONFIRM) shouldBe "Ask me first"
        texts.values.mode(RuleMode.AUTO) shouldBe "Add automatically"
        texts.values.day(LocalDate.of(2026, 12, 1)) shouldBe "Dec 1"
        texts.values.date(LocalDate.of(2027, 12, 1)) shouldBe "Dec 1, 2027"
    }

    @Test
    fun `a date's outcome and the phrases read as the plan words them`() {
        texts.outcomes.addedAutomatically shouldBe "added automatically"
        texts.outcomes.confirmed shouldBe "you confirmed"
        texts.outcomes.skipped shouldBe "skipped"
        texts.outcomes.waiting shouldBe "waiting for you"
        texts.phrases.change("Amount", "₹649.00", "₹699.00") shouldBe "Amount ₹649.00 → ₹699.00"
        texts.phrases.fact("Name", "Netflix") shouldBe "Name Netflix"
        texts.phrases.dated("Dec 1", texts.outcomes.skipped) shouldBe "Dec 1: skipped"
        texts.moment shouldBe moment
    }
}
