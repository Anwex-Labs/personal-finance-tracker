package dev.imagh.pft.app.ui.loans

import dev.imagh.pft.app.ui.transactions.NameLookups
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.loan.LoanOverview
import dev.imagh.pft.ledger.query.LedgerEntry
import dev.imagh.pft.ledger.transaction.LedgerTransaction
import dev.imagh.pft.ledger.transaction.TransactionService
import dev.imagh.pft.ledger.tx.TransactionRunner
import dev.imagh.pft.recurring.RecurringOverview
import dev.imagh.pft.recurring.loan.LoanScheduleService
import java.time.LocalDate

/**
 * What the loan detail reads (slice F6c, plan FD8, FD11), in **one transaction**, so the loan, its progress, its EMIs,
 * its schedule and its next date, and the names a row points at all come from one moment. Reads only: nothing is
 * generated or written, and nothing is logged.
 *
 * @param runner runs the whole read as one transaction.
 * @param loans core's detail of a loan: its progress, its newest EMIs, how many it has and its converted purchases.
 * @param schedules the loan's live EMI rule (`scheduleOf`).
 * @param recurring core's detail of a rule: its next date. Also what the confirm sheet reads why a date cannot be
 *   added from.
 * @param transactions gives an EMI its lines, which a row needs.
 * @param names every account, category and tag a row or the schedule can point at, archived ones included.
 */
internal class LoanDetailReads(
    private val runner: TransactionRunner,
    private val loans: LoanOverview,
    private val schedules: LoanScheduleService,
    val recurring: RecurringOverview,
    private val transactions: TransactionService,
    private val names: suspend () -> NameLookups,
) {
    /**
     * Loan [id] as of [today], or null when there is no such live loan. A loan whose rows are corrupt is not caught:
     * it fails loudly, as on the list.
     */
    suspend fun read(
        id: LoanId,
        today: LocalDate,
    ): LoanDetailRead? =
        runner.inTransaction {
            loans.detail(id)?.let { detail ->
                LoanDetailRead(
                    detail = detail,
                    schedule = schedules.scheduleOf(id)?.let { recurring.detail(it.meta.id, today) },
                    emis = detail.emis.mapNotNull { entryOf(it) },
                    converted = detail.converted.mapNotNull { entryOf(it) },
                    names = names(),
                )
            }
        }

    /** [transaction] with its live lines, as the rows are built from; null if it is gone (not within one read). */
    private suspend fun entryOf(transaction: LedgerTransaction): LedgerEntry.Single? =
        transactions.get(transaction.meta.id)?.let { LedgerEntry.Single(it.transaction, it.lines) }
}
