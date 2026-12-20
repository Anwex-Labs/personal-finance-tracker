package dev.imagh.pft.app.ui.loans

import dev.imagh.pft.app.ui.common.HistoryNames
import dev.imagh.pft.app.ui.common.resolve
import dev.imagh.pft.ledger.audit.AuditEntry
import dev.imagh.pft.ledger.audit.AuditQueries
import dev.imagh.pft.ledger.identity.IdentityService
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.query.RecordNames

/**
 * The audit rows behind a loan's history and the names they need.
 *
 * @property entries the loan's own rows, in no promised order; the mapper sorts them.
 * @property names the names the rows point at: the users and devices that wrote them.
 */
internal class LoanHistoryRead(
    val entries: List<AuditEntry>,
    val names: HistoryNames,
)

/**
 * Reads the audit trail of a loan and the names it needs: user and device through [IdentityService]. A loan's rows
 * point at no account, category or tag, so [names] is only handed to the shared resolver. Reads only; nothing is
 * logged. It makes plain reads, so the caller may run it inside the transaction of the rest of the detail's read.
 */
internal class LoanHistorySource(
    private val audit: AuditQueries,
    private val identity: IdentityService,
    private val names: RecordNames,
) {
    /** The history rows of loan [id] (a deleted loan's included) and the names they point at. */
    suspend fun read(id: LoanId): LoanHistoryRead {
        val entries = audit.forLoan(id)
        val refs = LoanHistoryMapper.referencedIds(entries)
        return LoanHistoryRead(entries, refs.resolve(identity, names))
    }
}
