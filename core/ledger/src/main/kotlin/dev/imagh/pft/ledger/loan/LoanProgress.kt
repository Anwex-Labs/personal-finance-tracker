package dev.imagh.pft.ledger.loan

import dev.imagh.pft.ledger.time.AnchoredDates
import dev.imagh.pft.ledger.transaction.LedgerTransaction
import dev.imagh.pft.money.Paise
import java.time.LocalDate

/**
 * How far a loan has got (plan FD7): a pure reading of the loan and the EMIs linked to it. Nothing is stored
 * (INT-6), so a deleted EMI drops out and a restored one returns with no bookkeeping.
 *
 * An itemised EMI counts its whole amount.
 *
 * @param paidCount EMIs paid in all: those before tracking plus the linked ones.
 * @param beforeTracking how many of them were paid before tracking began.
 * @param paidInApp the sum of the linked EMIs' amounts (exact).
 * @param leftCount how many EMIs remain, or null with no tenure; never below 0.
 * @param leftToPay what remains to pay at the loan's EMI, or null with no tenure.
 * @param lastEmiDate the date of the final EMI (clamped to a short month), or null with no tenure.
 * @param progressBps how much is paid, in basis points (0 to 10 000, rounded down), or null with no tenure.
 * @param allPaid whether every EMI is paid; always false with no tenure.
 */
data class LoanProgress(
    val paidCount: Int,
    val beforeTracking: Int,
    val paidInApp: Paise,
    val leftCount: Int?,
    val leftToPay: Paise?,
    val lastEmiDate: LocalDate?,
    val progressBps: Int?,
    val allPaid: Boolean,
) {
    /** The progress of one loan. */
    companion object {
        private const val FULL_BPS = 10_000L

        /**
         * The progress of [loan] given [emis], its live linked transactions. The caller supplies the right
         * ones (expenses with `loanId == loan.id`, not deleted); they are counted as they are.
         *
         * @throws ArithmeticException if an amount does not fit in a `Long`; never wraps.
         */
        fun of(
            loan: Loan,
            emis: List<LedgerTransaction>,
        ): LoanProgress {
            val paidCount = loan.emisBeforeTracking + emis.size
            val paidInApp = emis.fold(Paise.ZERO) { sum, emi -> sum + emi.amount }
            val tenure = loan.tenureMonths ?: return withoutTenure(loan, paidCount, paidInApp)
            val leftCount = maxOf(0, tenure - paidCount)
            return LoanProgress(
                paidCount = paidCount,
                beforeTracking = loan.emisBeforeTracking,
                paidInApp = paidInApp,
                leftCount = leftCount,
                leftToPay = Paise(Math.multiplyExact(loan.emiAmount.value, leftCount.toLong())),
                lastEmiDate = AnchoredDates.monthsFrom(loan.firstEmiDate, tenure - 1L),
                progressBps = minOf(FULL_BPS, paidCount * FULL_BPS / tenure).toInt(),
                allPaid = paidCount >= tenure,
            )
        }

        private fun withoutTenure(
            loan: Loan,
            paidCount: Int,
            paidInApp: Paise,
        ) = LoanProgress(
            paidCount = paidCount,
            beforeTracking = loan.emisBeforeTracking,
            paidInApp = paidInApp,
            leftCount = null,
            leftToPay = null,
            lastEmiDate = null,
            progressBps = null,
            allPaid = false,
        )
    }
}
