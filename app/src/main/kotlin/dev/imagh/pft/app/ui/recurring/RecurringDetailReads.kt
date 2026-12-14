package dev.imagh.pft.app.ui.recurring

import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.ledger.query.RecordNames
import dev.imagh.pft.ledger.transaction.TransactionService
import dev.imagh.pft.ledger.tx.TransactionRunner
import dev.imagh.pft.recurring.RecurringOverview
import dev.imagh.pft.recurring.RecurringRule
import java.time.LocalDate

/**
 * What the rule detail reads (plan ED13, ED18), in **one transaction**, so the rule, its dates, the names of what it
 * references, which of its added dates still have their transaction and its history all come from one moment. Reads
 * only: nothing is generated or written, and nothing is logged.
 *
 * @param runner runs the whole read as one transaction.
 * @param overview core's detail of a rule: its next date, its newest occurrences and the references it can no longer
 *   use. Also what the confirm sheet reads why a date cannot be added from.
 * @param recordNames the name of an account, category or tag **whatever its state**, so an archived or deleted
 *   reference is still named.
 * @param transactions finds out whether the transaction an occurrence added still exists.
 * @param history the audit rows of the rule and of its dates, with the names they point at (the History section).
 */
internal class RecurringDetailReads(
    private val runner: TransactionRunner,
    val overview: RecurringOverview,
    private val recordNames: RecordNames,
    private val transactions: TransactionService,
    private val history: RecurringHistorySource,
) {
    /**
     * Rule [id] as of [today], or null when there is no such live rule. A rule whose rows are corrupt is not caught:
     * it fails loudly, as on the list.
     */
    suspend fun read(
        id: RecurringRuleId,
        today: LocalDate,
    ): RecurringDetailRead? =
        runner.inTransaction {
            overview.detail(id, today)?.let { detail ->
                RecurringDetailRead(
                    detail = detail,
                    names = namesOf(detail.rule),
                    liveTransactions =
                        detail.recent
                            .mapNotNull { it.transactionId }
                            .filterTo(HashSet<TransactionId>()) { transactions.get(it) != null },
                    history = history.read(id),
                )
            }
        }

    /**
     * The names [rule]'s references have. Tag names are sorted ignoring case (names are unique ignoring case, so the
     * order is total); a reference with no record at all has no name.
     */
    private suspend fun namesOf(rule: RecurringRule): RuleNames =
        RuleNames(
            account = recordNames.account(rule.accountId),
            toAccount = rule.toAccountId?.let { recordNames.account(it) },
            category = rule.categoryId?.let { recordNames.category(it) },
            tags = rule.tagIds.mapNotNull { recordNames.tag(it) }.sortedWith(String.CASE_INSENSITIVE_ORDER),
        )
}
