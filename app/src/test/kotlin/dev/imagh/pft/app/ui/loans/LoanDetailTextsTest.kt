package dev.imagh.pft.app.ui.loans

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.imagh.pft.R
import dev.imagh.pft.app.ui.loans.LoanFixtures.emiRule
import dev.imagh.pft.app.ui.loans.LoanFixtures.loan
import dev.imagh.pft.app.ui.loans.LoanFixtures.read
import dev.imagh.pft.recurring.RuleMode
import io.kotest.matchers.shouldBe
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.util.Locale

/**
 * The real words of the loan detail ([loanDetailWords] over the app's string resources and the US locale, slice F6c),
 * read through the mapper so each line is what the plan words it. [LoanDetailMapperTest] proves the mapper puts the
 * pieces together with stand-in words; this proves they read right.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LoanDetailTextsTest {
    private val resources = ApplicationProvider.getApplicationContext<Context>().resources
    private val texts = loanTexts(resources)
    private val words = loanDetailWords(resources, Locale.US)

    private fun model(read: LoanDetailRead) = LoanDetailMapper.model(read, texts, words)

    @Test
    fun `the header and the progress read as the plan words them`() {
        val model =
            model(
                read(
                    loan(name = "Home loan", lender = "HDFC Bank", fragment = "1234", tenure = 240, before = 36),
                    paid = 38,
                ),
            )

        model.subtitle shouldBe "HDFC Bank ··1234"
        model.amount.caption shouldBe "a month"
        model.progress shouldBe "38 of 240 EMIs paid · ₹50,50,000.00 left · last EMI Dec 2042"
        model.beforeTracking shouldBe "Includes 36 EMIs paid before tracking"
        model.meter!!.label shouldBe "Progress 15%"
    }

    @Test
    fun `a loan with no tenure says so, and one EMI is singular`() {
        model(read(loan(tenure = null), paid = 2)).progress shouldBe "2 EMIs paid · Tenure not set"
        model(read(loan(tenure = null), paid = 1)).progress shouldBe "1 EMI paid · Tenure not set"
        model(read(loan(before = 1), paid = 3)).beforeTracking shouldBe "Includes 1 EMI paid before tracking"
    }

    @Test
    fun `the next EMI and the earlier ones read as dates and counts`() {
        val model = model(read(nextDue = LocalDate.of(2027, 1, 5)))

        model.next!!.text shouldBe "Next EMI Jan 5, 2027"
        words.lines.earlier(28) shouldBe "and 28 earlier"
    }

    @Test
    fun `the facts read as the plan words them`() {
        val model =
            model(read(loan(lender = "HDFC Bank", tenure = 240, principalRupees = 3_000_000, rateBps = 855)))

        model.facts.map { it.label to it.value } shouldBe
            listOf(
                "Lender" to "HDFC Bank",
                "Principal" to "₹30,00,000.00",
                "Interest rate" to "8.55%",
                "First EMI" to "Jan 5, 2023",
                "Tenure" to "240 months",
                "Schedule" to "Pays from HDFC Savings · asks you",
            )
    }

    @Test
    fun `a schedule that adds automatically and a tenure of one month`() {
        val oneMonth = loan(tenure = 1)

        model(read(oneMonth, rule = emiRule(oneMonth, RuleMode.AUTO))).facts.map { it.value } shouldBe
            listOf("HDFC Bank", "Jan 5, 2023", "1 month", "Pays from HDFC Savings · adds automatically")
    }

    @Test
    fun `the form's sentence about a start too long ago is short and fixed`() {
        resources.getString(R.string.loan_schedule_too_old) shouldBe
            "The first EMI to track is too long ago to schedule."
    }
}
