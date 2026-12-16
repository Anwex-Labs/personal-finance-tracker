package dev.imagh.pft.app.data.loan

import dev.imagh.pft.app.data.common.EntityMapper
import dev.imagh.pft.app.data.common.MetaMapper
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.loan.Loan
import dev.imagh.pft.ledger.loan.LoanLimits
import dev.imagh.pft.ledger.validation.LedgerLimits
import dev.imagh.pft.money.Paise
import java.time.LocalDate
import java.time.format.DateTimeParseException

/**
 * Maps a core [Loan] to its [LoanEntity] row and back.
 *
 * A stored loan is untrusted on read (a corrupt row, or data synced from a newer version in M2), and a loan
 * **drives an EMI schedule**, so an inconsistent one **fails closed** with `IllegalStateException`, never a
 * fallback (plan §4). Each message names the **column** and never the stored value (CLAUDE.md §3.7). The checks
 * are explicit and independent, and run before [Loan] is built: its own `init` would refuse the same
 * disagreements, but with a different exception type and no column named.
 *
 * What the mapper checks (the ranges are FD2's): an `emi_amount` or `principal` that is not positive or is over
 * the largest amount, a `tenure_months` outside 1 to [LoanLimits.MAX_TENURE_MONTHS], an `interest_rate_bps`
 * outside 0 to [LoanLimits.MAX_RATE_BPS], `emis_before_tracking` below zero or not fewer than the tenure (at
 * most [LoanLimits.MAX_TENURE_MONTHS] when there is none), and an unparsable `first_emi_date` or `closed_on`.
 */
object LoanMapper : EntityMapper<Loan, LoanEntity> {
    override fun toRow(model: Loan): LoanEntity =
        LoanEntity(
            meta = MetaMapper.toColumns(model.meta),
            lender = model.lender,
            name = model.name,
            accountFragment = model.accountFragment,
            emiAmount = model.emiAmount.value,
            firstEmiDate = model.firstEmiDate.toString(),
            tenureMonths = model.tenureMonths,
            emisBeforeTracking = model.emisBeforeTracking,
            principal = model.principal?.value,
            interestRateBps = model.interestRateBps,
            closedOn = model.closedOn?.toString(),
        )

    /**
     * The loan stored in [row].
     *
     * @throws IllegalStateException if any stored value is out of its range or unparsable (the message names the
     *   column, never the value).
     */
    override fun toModel(row: LoanEntity): Loan {
        val firstEmiDate = parseDate(row.firstEmiDate, "first_emi_date")
        val closedOn = row.closedOn?.let { parseDate(it, "closed_on") }
        requireAmount(row.emiAmount, "emi_amount")
        row.principal?.let { requireAmount(it, "principal") }
        requireTenureAndProgress(row)
        check(row.interestRateBps == null || row.interestRateBps in 0..LoanLimits.MAX_RATE_BPS) {
            outOfRange("interest_rate_bps")
        }
        return Loan(
            meta = MetaMapper.toMeta(row.meta, ::LoanId),
            lender = row.lender,
            name = row.name,
            accountFragment = row.accountFragment,
            emiAmount = Paise(row.emiAmount),
            firstEmiDate = firstEmiDate,
            tenureMonths = row.tenureMonths,
            emisBeforeTracking = row.emisBeforeTracking,
            principal = row.principal?.let(::Paise),
            interestRateBps = row.interestRateBps,
            closedOn = closedOn,
        )
    }

    /** The tenure and the EMIs paid before tracking: each its own check, so a mutation of one fails on its own. */
    private fun requireTenureAndProgress(row: LoanEntity) {
        check(row.tenureMonths == null || row.tenureMonths in 1..LoanLimits.MAX_TENURE_MONTHS) {
            outOfRange("tenure_months")
        }
        check(row.emisBeforeTracking >= 0) { outOfRange("emis_before_tracking") }
        check(row.emisBeforeTracking < (row.tenureMonths ?: (LoanLimits.MAX_TENURE_MONTHS + 1))) {
            outOfRange("emis_before_tracking")
        }
    }

    private fun requireAmount(
        stored: Long,
        column: String,
    ) = check(stored in 1..LedgerLimits.MAX_AMOUNT.value) { outOfRange(column) }

    private fun outOfRange(column: String) = "A loan row has a value out of range in column $column"

    private fun parseDate(
        stored: String,
        column: String,
    ): LocalDate =
        try {
            LocalDate.parse(stored)
        } catch (_: DateTimeParseException) {
            error("A loan row has an unparsable date in column $column")
        }
}
