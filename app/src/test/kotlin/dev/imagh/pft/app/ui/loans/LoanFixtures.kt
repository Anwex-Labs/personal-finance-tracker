package dev.imagh.pft.app.ui.loans

import dev.imagh.pft.ledger.entity.EntityMeta
import dev.imagh.pft.ledger.ids.DeviceId
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.ids.UserId
import dev.imagh.pft.ledger.loan.Loan
import dev.imagh.pft.ledger.loan.LoanProgress
import dev.imagh.pft.ledger.loan.LoanSummary
import dev.imagh.pft.money.Paise
import java.time.Instant
import java.time.LocalDate

/** Hand-built loans and their progress for the Loans row tests: fake data only, no repositories. */
internal object LoanFixtures {
    private val created = Instant.parse("2026-11-01T00:00:00Z")

    /** A loan with the pieces a test cares about; the rest is a 25,000 rupee EMI from 5 Jan 2023. */
    @Suppress("LongParameterList")
    fun loan(
        name: String? = "Home loan",
        lender: String = "HDFC Bank",
        rupees: Long = 25_000,
        tenure: Int? = 240,
        before: Int = 0,
        closedOn: LocalDate? = null,
    ): Loan =
        Loan(
            meta = EntityMeta(LoanId("l-${name ?: lender}"), created, created, UserId("u"), DeviceId("d")),
            lender = lender,
            name = name,
            accountFragment = null,
            emiAmount = Paise(rupees * 100),
            firstEmiDate = LocalDate.of(2023, 1, 5),
            tenureMonths = tenure,
            emisBeforeTracking = before,
            principal = null,
            interestRateBps = null,
            closedOn = closedOn,
        )

    /**
     * A summary whose progress is built by hand from [paid] EMIs of the loan's tenure, as core's `LoanProgress.of`
     * would give it: `leftToPay` is the EMI times what remains (never below zero), and `progressBps` rounds down.
     */
    fun summary(
        loan: Loan = loan(),
        paid: Int = 38,
    ): LoanSummary {
        val tenure = loan.tenureMonths
        val progress =
            LoanProgress(
                paidCount = paid,
                beforeTracking = loan.emisBeforeTracking,
                paidInApp = Paise(0),
                leftCount = tenure?.let { maxOf(0, it - paid) },
                leftToPay = tenure?.let { Paise(loan.emiAmount.value * maxOf(0, it - paid)) },
                lastEmiDate = null,
                progressBps = tenure?.let { minOf(10_000, paid * 10_000 / it) },
                allPaid = tenure != null && paid >= tenure,
            )
        return LoanSummary(loan, progress)
    }
}
