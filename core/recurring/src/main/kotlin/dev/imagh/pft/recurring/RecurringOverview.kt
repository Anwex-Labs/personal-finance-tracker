package dev.imagh.pft.recurring

import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.ledger.tx.TransactionRunner
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.ledger.validation.Validation
import java.time.LocalDate

/**
 * The reads behind the Recurring screen, the Home reminder and the rule detail (plan ED13). Each is one
 * transaction, so a screen sees one consistent moment, and **none writes anything**: a date falls due only when
 * [RecurringCatchUp] records it, never because a screen looked. Deleted rules are on no list; a waiting date is
 * listed whatever its rule's status, so a paused rule's unsettled dates do not vanish.
 *
 * Every list has a documented order that ends in the rule's id, so equal names and dates never reorder between
 * reads. Nothing here logs or puts user text in an error (CLAUDE.md §3.7).
 *
 * @param runner the transaction each read runs in.
 * @param stores the rule and occurrence stores.
 * @param templateCheck finds the references a rule can no longer use.
 */
class RecurringOverview(
    private val runner: TransactionRunner,
    stores: RecurringStores,
    private val templateCheck: RecurringTemplateCheck,
) {
    private val rules = stores.rules
    private val occurrences = stores.occurrences

    /** The waiting dates, the active rules and the inactive rules as of [today]. */
    suspend fun lists(today: LocalDate): RecurringLists =
        runner.inTransaction {
            val all = load()
            RecurringLists(
                needsYou = all.needsYou(today),
                active =
                    all
                        .filter { it.rule.status == RuleStatus.ACTIVE }
                        .map { RuleSummary(it.rule, RuleDates.next(it.rule, it.processed, today)) }
                        .sortedWith(
                            compareBy<RuleSummary, LocalDate?>(nullsLast()) { it.nextDue }
                                .thenBy { Validation.nameKey(it.rule.name) }
                                .thenBy { it.rule.meta.id.value },
                        ),
                inactive =
                    all
                        .filter { it.rule.status != RuleStatus.ACTIVE }
                        .map { RuleSummary(it.rule, null) }
                        .sortedWith(compareBy({ Validation.nameKey(it.rule.name) }, { it.rule.meta.id.value })),
            )
        }

    /**
     * The dates of active rules due in `[today, today + days]` that have no occurrence, soonest first, then by
     * name, then rule id. A rule due more than once in the window appears once per date.
     *
     * @param days how far ahead, 0 (today only) to [RecurringLimits.MAX_LOOKAHEAD_DAYS].
     * @throws LedgerError.InvalidRange for a window outside that.
     */
    suspend fun upcoming(
        today: LocalDate,
        days: Int,
    ): List<DueItem> {
        if (days !in 0..RecurringLimits.MAX_LOOKAHEAD_DAYS) throw LedgerError.InvalidRange()
        return runner.inTransaction { load().upcoming(today, days) }
    }

    /**
     * The Home reminder as of [today]: the waiting dates, then the dates due in the next
     * [RecurringLimits.LOOKAHEAD_DAYS], cut to [RecurringLimits.HOME_ROWS] rows.
     */
    suspend fun home(today: LocalDate): HomeUpcoming =
        runner.inTransaction {
            val all = load()
            val waiting = all.needsYou(today)
            val soon = all.upcoming(today, RecurringLimits.LOOKAHEAD_DAYS)
            val shownWaiting = waiting.take(RecurringLimits.HOME_ROWS)
            HomeUpcoming(
                needsYou = shownWaiting,
                upcoming = soon.take(RecurringLimits.HOME_ROWS - shownWaiting.size),
                total = waiting.size + soon.size,
            )
        }

    /** The detail of rule [id] as of [today], or null when there is no such rule or it is deleted. */
    suspend fun detail(
        id: RecurringRuleId,
        today: LocalDate,
    ): RuleDetail? =
        runner.inTransaction {
            rules.getLive(id)?.let { rule ->
                val all = occurrences.forRule(id)
                RuleDetail(
                    rule = rule,
                    nextDue = RuleDates.next(rule, all.map { it.dueDate }.toSet(), today),
                    recent = all.sortedByDescending { it.dueDate }.take(RecurringLimits.DETAIL_DATES),
                    problems = templateCheck.problems(rule),
                )
            }
        }

    /** Every live rule with its occurrences. */
    private suspend fun load(): List<RuleRows> = rules.allLive().map { RuleRows(it, occurrences.forRule(it.meta.id)) }
}

/** A live rule and every occurrence it has. */
private class RuleRows(
    val rule: RecurringRule,
    val occurrences: List<Occurrence>,
) {
    /** The due dates that have a row, whatever its state. */
    val processed: Set<LocalDate> = occurrences.mapTo(HashSet()) { it.dueDate }
}

/** Waiting dates of every rule: oldest first, then name, then rule id. */
private fun List<RuleRows>.needsYou(today: LocalDate): List<DueItem> =
    flatMap { rows ->
        rows.occurrences
            .filter { it.state == OccurrenceState.PENDING }
            .map {
                DueItem(rows.rule, it.dueDate, overdue = it.dueDate < today, blocked = rows.rule.mode == RuleMode.AUTO)
            }
    }.sortedWith(dueOrder())

/** Dates of active rules due within [days] of [today] that have no row, in the same order. */
private fun List<RuleRows>.upcoming(
    today: LocalDate,
    days: Int,
): List<DueItem> =
    flatMap { rows ->
        RuleDates
            .between(rows.rule, rows.processed, today, today.plusDays(days.toLong()))
            .map { DueItem(rows.rule, it, overdue = false, blocked = false) }
    }.sortedWith(dueOrder())

/** Date, then name without case, then rule id: ties are broken by something stable. */
private fun dueOrder(): Comparator<DueItem> =
    compareBy<DueItem> { it.dueDate }
        .thenBy { Validation.nameKey(it.rule.name) }
        .thenBy { it.rule.meta.id.value }
