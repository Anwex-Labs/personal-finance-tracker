package dev.imagh.pft.ledger.loan

/**
 * The loans a list screen shows, split in two: [open] and [closed]. A deleted loan is in neither. Each list is
 * sorted by name ignoring case (the loan's name, else its lender), then by id, so equal names never reorder
 * between reads.
 */
data class LoanLists(
    val open: List<LoanSummary>,
    val closed: List<LoanSummary>,
)
