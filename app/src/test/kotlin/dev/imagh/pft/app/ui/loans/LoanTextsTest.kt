package dev.imagh.pft.app.ui.loans

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.imagh.pft.app.ui.loans.LoanFixtures.loan
import dev.imagh.pft.app.ui.loans.LoanFixtures.summary
import dev.imagh.pft.ledger.loan.LoanLists
import io.kotest.matchers.shouldBe
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The real words of the Loans screen ([loanTexts] over the app's string resources, slice F6a): the fragments of a row
 * and the subtitle, read through the mapper so the whole line is what the plan words it.
 * [LoanRowMapperTest] proves the mapper puts the pieces together with stand-in words; this proves they read right.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LoanTextsTest {
    private val texts = loanTexts(ApplicationProvider.getApplicationContext<Context>().resources)

    @Test
    fun `an open loan's row reads as the plan words it`() {
        val row = LoanRowMapper.openRow(summary(loan(), paid = 38), texts, onClick = null)

        row.supporting shouldBe "₹25,000.00 a month · 38 of 240 paid"
        row.progress!!.label shouldBe "Progress 15%"
        row.trailing!!.caption shouldBe "left to pay"
    }

    @Test
    fun `a loan with no tenure reads only the paid count`() {
        val row = LoanRowMapper.openRow(summary(loan(tenure = null), paid = 2), texts, onClick = null)

        row.supporting shouldBe "₹25,000.00 a month · 2 paid"
    }

    @Test
    fun `the pills are All paid and Closed`() {
        LoanRowMapper.openRow(summary(loan(tenure = 12), paid = 12), texts, onClick = null).badge!!.label shouldBe
            "All paid"
        LoanRowMapper.closedRow(summary(loan(), paid = 3), texts, onClick = null).badge!!.label shouldBe "Closed"
    }

    @Test
    fun `the subtitle is n open, or None yet with no loans at all`() {
        LoanRowMapper.subtitle(LoanLists(listOf(summary(), summary(loan(name = "B"))), emptyList()), texts) shouldBe
            "2 open"
        LoanRowMapper.subtitle(LoanLists(emptyList(), emptyList()), texts) shouldBe "None yet"
    }
}
