package dev.imagh.pft.app.ui.loans

/**
 * Which of the two loan actions the picker is for (slice F7a): both ask "which loan?", but only a purchase turned
 * into an EMI can also start a new loan.
 */
internal enum class LoanPick {
    /** "Link to a loan": the expense is one EMI of the loan. */
    Link,

    /** "Converted to EMI": the expense is the purchase the loan paid for. */
    Convert,
}
