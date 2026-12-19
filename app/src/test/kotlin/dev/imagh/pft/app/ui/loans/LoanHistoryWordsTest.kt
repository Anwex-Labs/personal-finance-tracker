package dev.imagh.pft.app.ui.loans

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.imagh.pft.app.ui.loans.LoanHistoryFixtures.created
import dev.imagh.pft.app.ui.loans.LoanHistoryFixtures.loan
import dev.imagh.pft.ledger.audit.AuditAction.DELETE
import dev.imagh.pft.ledger.audit.AuditAction.RESTORE
import dev.imagh.pft.ledger.audit.AuditAction.UPDATE
import dev.imagh.pft.ledger.audit.AuditEntry
import io.kotest.matchers.shouldBe
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

/**
 * The real words of the loan history ([buildLoanHistoryTexts] over the app's string resources and the US locale,
 * slice F F6d), read through the mapper so each line is what the plan words it. [LoanHistoryMapperTest] proves the
 * mapper puts the pieces together with stand-in words; this proves they read right.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LoanHistoryWordsTest {
    private val resources = ApplicationProvider.getApplicationContext<Context>().resources
    private val texts =
        buildLoanHistoryTexts(resources, loanDetailWords(resources, Locale.US), LoanHistoryFixtures.texts.moment)

    private fun history(vararg rows: AuditEntry) =
        LoanHistoryMapper.toHistory(rows.toList(), LoanHistoryFixtures.names, texts)

    @Test
    fun `a creation reads as the detail's own words`() {
        val shown = history(created()).single()

        shown.title shouldBe "Created"
        shown.changes shouldBe
            listOf(
                "Lender HDFC Bank",
                "Name Home loan",
                "EMI ₹24,500.00",
                "Tenure 240 months",
                "Principal ₹50,00,000.00",
                "Interest rate 8.55%",
                "First EMI Jan 5, 2023",
                "EMIs already paid 36",
                "Loan account ··4321",
            )
        shown.byline shouldBe "by Akash on Pixel"
    }

    @Test
    fun `the edits and the lifecycle read as the plan words them`() {
        val shown =
            history(
                loan("e1", "2026-11-01T00:00:00Z", UPDATE, "emi_amount" to ("2450000" to "2500000")),
                loan("e2", "2026-11-02T00:00:00Z", UPDATE, "tenure_months" to ("240" to "228")),
                loan("e3", "2026-11-03T00:00:00Z", UPDATE, "tenure_months" to ("12" to "1")),
                loan("e4", "2026-11-04T00:00:00Z", UPDATE, "closed_on" to (null to "2026-11-04")),
                loan("e5", "2026-11-05T00:00:00Z", UPDATE, "closed_on" to ("2026-11-04" to null)),
                loan("e6", "2026-11-06T00:00:00Z", DELETE),
                loan("e7", "2026-11-07T00:00:00Z", RESTORE),
                loan("e8", "2026-11-08T00:00:00Z", UPDATE, "emi_amount" to ("2450000" to "x")),
                loan("e9", "2026-11-09T00:00:00Z", UPDATE, "principal" to (null to "100000")),
            ).reversed().map { it.title to it.changes }

        shown shouldBe
            listOf(
                "Edited" to listOf("EMI ₹24,500.00 → ₹25,000.00"),
                "Edited" to listOf("Tenure 240 → 228 months"),
                "Edited" to listOf("Tenure 12 → 1 month"),
                "Closed" to emptyList(),
                "Reopened" to emptyList(),
                "Deleted" to emptyList(),
                "Restored" to emptyList(),
                "Edited" to listOf("EMI ₹24,500.00 → unknown"),
                "Edited" to listOf("Principal none → ₹1,000.00"),
            )
    }
}
