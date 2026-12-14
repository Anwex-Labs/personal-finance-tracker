package dev.imagh.pft.app.ui.recurring

import dev.imagh.pft.app.ui.common.HistoryNames
import dev.imagh.pft.app.ui.common.resolve
import dev.imagh.pft.ledger.audit.AuditEntry
import dev.imagh.pft.ledger.audit.AuditQueries
import dev.imagh.pft.ledger.identity.IdentityService
import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.ledger.query.RecordNames

/**
 * The audit rows behind a rule's history and the names they need.
 *
 * @property entries the rows of the rule and of its dates, in no promised order; the mapper sorts them.
 * @property names the names the rows point at.
 */
internal class RecurringHistoryRead(
    val entries: List<AuditEntry>,
    val names: HistoryNames,
)

/**
 * Reads the audit trail of a recurring rule and the names it needs: user and device through [IdentityService], an
 * account, category or tag through [RecordNames], which also names archived and deleted ones. Reads only; nothing is
 * logged. It makes plain reads, so the caller may run it inside the transaction of the rest of the detail's read.
 */
internal class RecurringHistorySource(
    private val audit: AuditQueries,
    private val identity: IdentityService,
    private val names: RecordNames,
) {
    /** The history rows of rule [id] (its dates included) and the names they point at. */
    suspend fun read(id: RecurringRuleId): RecurringHistoryRead {
        val entries = audit.forRecurringRule(id)
        val refs = RecurringHistoryMapper.referencedIds(entries)
        return RecurringHistoryRead(entries, refs.resolve(identity, names))
    }
}
