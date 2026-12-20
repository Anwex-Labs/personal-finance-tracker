package dev.imagh.pft.ledger.loan

/**
 * The loan feature's static limits (CLAUDE.md §3.5: static values live in typed code, not the database).
 * Per-loan values (the EMI, the tenure, the rate) are data and are audited; these are the bounds around them.
 */
object LoanLimits {
    /** Longest tenure, in months: 50 years, longer than any home loan. */
    const val MAX_TENURE_MONTHS = 600

    /** Highest interest rate, in basis points (hundredths of a percent): 10 000 is 100%. 0 is a no-cost EMI. */
    const val MAX_RATE_BPS = 10_000

    /** How many EMIs a loan's detail lists before "and n earlier" (plan FD8). */
    const val DETAIL_ROWS = 24
}
