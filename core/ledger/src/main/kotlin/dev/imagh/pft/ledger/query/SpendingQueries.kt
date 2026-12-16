package dev.imagh.pft.ledger.query

/**
 * The read side of spending (slice D, BD3): what budgets (now) and statistics (later) count. It is its own
 * small interface rather than a method of [TransactionQueries] so a core test can use a one-method fake
 * (`InMemorySpendingQueries`) instead of faking the seven unrelated reads of [TransactionQueries]. Implemented
 * with Room in `app` (`RoomTransactionQueries`).
 */
interface SpendingQueries {
    /**
     * The live **expense** transactions that happened inside [window] (half open: `startMs` is in, `endMs` is
     * out), each with **all** its live lines (a removed line is never read), newest first; an exact tie is
     * ordered by the transaction id ascending. Income and both legs of a transfer are never read, and a deleted
     * transaction is not. **A converted purchase is never read** (`neutralisedByLoanId` set, slice F FD6: the
     * loan's EMIs stand for it, so no budget counts it, with or without lines); an EMI is an ordinary expense.
     * `Totals.of` and `TransactionQueryDao.directionTotals` apply the same rule to the totals and the balances.
     * **Never capped**: spend must not be silently cut, so the result may be as long as the
     * ledger.
     *
     * An expense has no transfer group, so every entry is a [LedgerEntry.Single].
     *
     * @throws IllegalStateException if a stored row is not one this build understands (fail closed).
     */
    suspend fun spendingBetween(window: TimeWindow): List<LedgerEntry.Single>
}
