package dev.imagh.pft.app.ui.transactions

import dev.imagh.pft.app.log.EntityAction
import dev.imagh.pft.app.ui.common.HistoryNames
import dev.imagh.pft.app.ui.common.resolve
import dev.imagh.pft.budget.BudgetNames
import dev.imagh.pft.ledger.audit.AuditEntry
import dev.imagh.pft.ledger.audit.AuditQueries
import dev.imagh.pft.ledger.identity.IdentityService
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.ids.GoalId
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.ledger.query.RecordNames
import dev.imagh.pft.ledger.transaction.LedgerTransaction
import dev.imagh.pft.ledger.transaction.TransactionLine
import dev.imagh.pft.ledger.transaction.TransactionService
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.TransferService
import dev.imagh.pft.ledger.transaction.TxnState
import dev.imagh.pft.ledger.tx.TransactionRunner
import java.time.LocalDate

/**
 * A stored transaction as the detail screen shows it: an expense or income with its items, or a transfer's two
 * legs shown as one.
 *
 * @property transaction the transaction (a transfer's outgoing leg).
 * @property lines its live items, by position (a transfer's outgoing leg has exactly one).
 * @property into a transfer's incoming leg, or null for an expense or income.
 */
internal class TransactionDetail(
    val transaction: LedgerTransaction,
    val lines: List<TransactionLine>,
    val into: LedgerTransaction?,
) {
    /** The id the edit form, Delete and Undo use: a transfer's outgoing leg (either leg's would do). */
    val id: String get() = transaction.meta.id.value

    /** "Mark verified" is offered for an unverified expense or income; a transfer leg is refused by core. */
    val canVerify: Boolean get() = into == null && transaction.state == TxnState.UNVERIFIED

    /** "Split into items" is offered for an expense or income with one item (a transfer is never itemised). */
    val canSplit: Boolean get() = into == null && lines.size == 1

    /** The goal this transaction counts towards, or null. A transfer's is on its incoming leg (plan GD4). */
    val goalId: GoalId? get() = (into ?: transaction).goalId

    /**
     * The goal actions this transaction offers (slice G6b, plan GD12): Remove for one that counts towards a goal,
     * else Add for any expense, income or transfer that is not a purchase converted into a loan (GD5).
     */
    val goalActions: List<EntityAction>
        get() =
            when {
                goalId != null -> listOf(EntityAction.UNLINK_GOAL)
                transaction.neutralisedByLoanId != null -> emptyList()
                else -> listOf(EntityAction.LINK_GOAL)
            }

    /**
     * The loan actions this transaction offers (slice F7a, plan FD13), in the order the overflow lists them: Link and
     * Convert for an expense with no loan link, Unlink for one that has a link (an EMI or a converted purchase), and
     * none for an income or a transfer (core refuses to link either). A goal contribution is not offered Convert,
     * which core refuses (slice G, GD5), but can still be an EMI.
     */
    val loanActions: List<EntityAction>
        get() {
            val linked = transaction.loanId != null || transaction.neutralisedByLoanId != null
            return when {
                transaction.type != TransactionType.EXPENSE -> emptyList()
                linked -> listOf(EntityAction.UNLINK_LOAN)
                goalId != null -> listOf(EntityAction.LINK_LOAN)
                else -> listOf(EntityAction.LINK_LOAN, EntityAction.CONVERT)
            }
        }
}

/**
 * The audit rows behind the history and the names they need.
 *
 * @property entries the rows of the transaction and its items (a transfer: the outgoing leg's rows plus the
 *   incoming leg's own), in no promised order; the mapper sorts them.
 * @property names the names the rows, and the transaction's own creator, point at.
 * @property incoming a transfer's incoming leg id, or null.
 */
internal class HistoryRead(
    val entries: List<AuditEntry>,
    val names: HistoryNames,
    val incoming: String?,
)

/**
 * What one read of a detail brings back.
 *
 * @property loanFact the "Loan" fact, or null when the transaction has no loan link.
 * @property loanChoices the open loans the picker offers; read only for a transaction that offers Link or Convert,
 *   empty otherwise.
 * @property goalFact the "Goal" fact, or null when the transaction counts towards no goal.
 * @property goalChoices the active goals the picker offers; read only for a transaction that offers Add to goal,
 *   empty otherwise.
 */
internal class DetailRead(
    val detail: TransactionDetail,
    val names: NameLookups,
    val history: HistoryRead,
    val loanFact: LoanFact? = null,
    val loanChoices: List<LoanChoice> = emptyList(),
    val goalFact: GoalFact? = null,
    val goalChoices: List<GoalChoice> = emptyList(),
)

/**
 * Reads the audit trail of a transaction and the names it needs: user and device through [IdentityService], an
 * account, category or tag through [RecordNames] and a budget through [BudgetNames], which also name deleted ones.
 * Reads only; nothing is logged.
 */
internal class HistorySource(
    private val audit: AuditQueries,
    private val identity: IdentityService,
    private val names: RecordNames,
    private val budgetNames: BudgetNames,
) {
    /** The history rows of [detail] and the names they point at, and those of the transaction's creator. */
    suspend fun read(detail: TransactionDetail): HistoryRead {
        val out = audit.forTransaction(detail.transaction.meta.id)
        // The incoming leg's own items repeat the outgoing leg's, so only the leg's own rows are taken.
        val into =
            detail.into?.let { leg ->
                audit.forTransaction(leg.meta.id).filter { it.entityId == leg.meta.id.value }
            }
        val entries = out + into.orEmpty()
        return HistoryRead(
            entries,
            namesFor(entries, detail.transaction),
            detail.into
                ?.meta
                ?.id
                ?.value,
        )
    }

    private suspend fun namesFor(
        entries: List<AuditEntry>,
        transaction: LedgerTransaction,
    ): HistoryNames {
        val refs = TransactionHistoryMapper.referencedIds(entries)
        return refs
            .copy(devices = refs.devices + transaction.meta.createdOnDeviceId)
            .resolve(identity, names) { budgetNames.name(BudgetId(it)) }
    }

    /** The name of each budget in [ids] that has one, whatever its state (archived and deleted ones included). */
    suspend fun budgetNames(ids: Set<BudgetId>): Map<BudgetId, String> =
        ids.mapNotNull { id -> budgetNames.name(id)?.let { id to it } }.toMap()
}

/**
 * The detail screen's way to the transaction services and the audit trail: it reads a transaction with its history
 * and writes the actions the screen has. One class so the ViewModel stays within the constructor-size limit. It
 * adds no rules of its own; core validates every write, and nothing here logs.
 *
 * @param transactions the expense and income service (also delete, restore and verify of a transfer's legs).
 * @param transfers reads a transfer with both legs.
 * @param runner makes one read one snapshot: the transaction, its history and the names agree.
 * @param names reads every account, category and tag a row can point at, archived ones included.
 * @param history reads the audit trail.
 * @param links names what a transaction is linked to, lists what it can be linked to and writes the links.
 */
internal class DetailStore(
    private val transactions: TransactionService,
    private val transfers: TransferService,
    private val runner: TransactionRunner,
    private val names: suspend () -> NameLookups,
    private val history: HistorySource,
    private val links: DetailLinks,
) {
    /**
     * The transaction [raw] (**untrusted text**) with its history and names, or null when there is nothing to show:
     * a blank, unknown or deleted id, a transfer whose group cannot be found, or a transaction with no live item
     * (core never stores one, so that is a corrupt row and fails closed). A transfer opens from either leg's id.
     * Reads are not caught: a corrupt row fails loudly. [today] is the user's day, for the read of the goals.
     */
    suspend fun read(
        raw: String,
        today: LocalDate,
    ): DetailRead? =
        runner.inTransaction {
            val found = if (raw.isBlank()) null else transactions.get(TransactionId(raw))
            val detail = found?.let { detailOf(it.transaction, it.lines) }
            detail?.let {
                val budgets = history.budgetNames(it.transaction.budgetIds)
                val choices = if (EntityAction.LINK_LOAN in it.loanActions) links.loans.openLoans() else emptyList()
                val goals = if (EntityAction.LINK_GOAL in it.goalActions) links.goals.choices(today) else emptyList()
                DetailRead(
                    it,
                    names().copy(budgets = budgets),
                    history.read(it),
                    links.loans.factOf(it.transaction),
                    choices,
                    links.goals.factOf(it.goalId),
                    goals,
                )
            }
        }

    private suspend fun detailOf(
        transaction: LedgerTransaction,
        lines: List<TransactionLine>,
    ): TransactionDetail? =
        when {
            transaction.type != TransactionType.TRANSFER ->
                if (lines.isEmpty()) null else TransactionDetail(transaction, lines, null)
            else ->
                transaction.transferGroupId
                    ?.let { transfers.get(it) }
                    ?.let { TransactionDetail(it.out.transaction, it.out.lines, it.into.transaction) }
        }

    /** Deletes [id] as a tombstone (a transfer: both legs). */
    suspend fun delete(id: TransactionId) {
        transactions.delete(id)
    }

    /** Marks [id] verified (audited). */
    suspend fun verify(id: TransactionId) {
        transactions.markVerified(id)
    }

    /** Brings the deleted goal [id] back (audited). */
    suspend fun restoreGoal(id: GoalId) = links.goals.restore(id)

    /** Links [id] as [target] says (audited). */
    suspend fun link(
        id: TransactionId,
        target: DetailLink,
    ) = links.link(id, target)

    /** Clears [id]'s link of [kind] (audited). */
    suspend fun unlink(
        id: TransactionId,
        kind: LinkKind,
    ) = links.unlink(id, kind)
}
