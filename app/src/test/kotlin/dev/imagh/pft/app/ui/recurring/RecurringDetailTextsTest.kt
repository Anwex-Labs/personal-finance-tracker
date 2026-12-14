package dev.imagh.pft.app.ui.recurring

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.imagh.pft.recurring.ProblemState
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.TemplateRecord
import io.kotest.matchers.shouldBe
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The real words of the rule detail ([recurringDetailWords] over the app's string resources, slice E E4d): the
 * statuses, the facts' labels and values, the Dates rows and the "Needs attention" line. [RecurringDetailMapperTest]
 * proves the mapper puts the right pieces together with stand-in words; this proves the pieces read as the plan words
 * them.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RecurringDetailTextsTest {
    private val words = recurringDetailWords(ApplicationProvider.getApplicationContext<Context>().resources)

    @Test
    fun `the statuses are words`() {
        words.status.active shouldBe "Active"
        words.status.paused shouldBe "Paused"
        words.status.cancelled shouldBe "Cancelled"
        words.status.stoppedSince("3 Nov") shouldBe "Stopped since 3 Nov"
    }

    @Test
    fun `the facts have the plan's labels and words`() {
        words.labels.schedule.repeats shouldBe "Repeats"
        words.labels.schedule.firstDue shouldBe "First due"
        words.labels.schedule.ends shouldBe "Ends"
        words.labels.schedule.whenDue shouldBe "When due"
        words.labels.accounts.account shouldBe "Account"
        words.labels.accounts.from shouldBe "From account"
        words.labels.accounts.to shouldBe "To account"
        words.labels.category shouldBe "Category"
        words.labels.tags shouldBe "Tags"
        words.values.never shouldBe "Never"
        words.values.endsOn("5 Mar 2027") shouldBe "On 5 Mar 2027"
        words.values.endsAfter(1) shouldBe "After 1 time"
        words.values.endsAfter(12) shouldBe "After 12 times"
        words.values.mode(RuleMode.CONFIRM) shouldBe "Ask me first"
        words.values.mode(RuleMode.AUTO) shouldBe "Add automatically"
        words.values.uncategorised shouldBe "Uncategorised"
        words.values.unknown shouldBe "Unknown"
    }

    @Test
    fun `the dates rows read as the plan words them`() {
        words.dates.nextDue("1 Jan") shouldBe "Next due 1 Jan"
        words.dates.row("1 Dec", words.dates.added) shouldBe "1 Dec · Added"
        words.dates.addedThenDeleted shouldBe "Added, then deleted"
        words.dates.skipped shouldBe "Skipped"
        words.dates.waiting shouldBe "Waiting"
    }

    @Test
    fun `needs attention names the reference and what is wrong with it`() {
        val record = words.attention.record(TemplateRecord.ACCOUNT)
        val item = words.attention.item(record, words.attention.state(ProblemState.ARCHIVED))

        item shouldBe "account archived"
        words.attention.needsAttention(item) shouldBe "Needs attention: account archived"
        words.attention.record(TemplateRecord.DESTINATION) shouldBe "destination account"
        words.attention.record(TemplateRecord.CATEGORY) shouldBe "category"
        words.attention.record(TemplateRecord.TAG) shouldBe "tag"
        words.attention.state(ProblemState.DELETED) shouldBe "deleted"
        words.attention.state(ProblemState.MISSING) shouldBe "missing"
    }
}
