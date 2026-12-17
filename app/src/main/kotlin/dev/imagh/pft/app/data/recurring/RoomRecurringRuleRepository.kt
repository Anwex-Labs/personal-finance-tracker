package dev.imagh.pft.app.data.recurring

import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.ledger.ids.TagId
import dev.imagh.pft.ledger.tx.TransactionRunner
import dev.imagh.pft.recurring.RecurringRule
import dev.imagh.pft.recurring.RecurringRuleRepository

/**
 * The Room implementation of core's [RecurringRuleRepository]. A rule is two kinds of rows: its
 * `recurring_rule` row and one `recurring_rule_tag` row per tag. This repository writes them **in one Room
 * transaction** ([runner]; it nests inside the service's own), so a bad tag id leaves neither the rule nor a
 * partial tag set behind, even when the repository is used outside a service transaction. [update] replaces the
 * tags: it deletes the rule's tag rows and inserts the new ones, because join rows are not entities (the audited
 * `tag_ids` diff is the record of the change, data-model.md).
 *
 * It does not extend `RoomEntityRepository`: the shared base maps one row to one model, and a rule needs its
 * tags to be complete. It keeps the base's no-row guard, [update] failing when no row matched, with a message
 * that names the kind only.
 *
 * Holds no business logic: the references, the name rules and the schedule are core's.
 */
class RoomRecurringRuleRepository(
    private val dao: RecurringRuleDao,
    private val runner: TransactionRunner,
) : RecurringRuleRepository {
    override val entityType = "recurring_rule"

    override suspend fun get(id: RecurringRuleId): RecurringRule? =
        dao.byId(id.value)?.let {
            withTags(listOf(it)).single()
        }

    override suspend fun getLive(id: RecurringRuleId): RecurringRule? = get(id)?.takeUnless { it.meta.isDeleted }

    override suspend fun insert(entity: RecurringRule) {
        runner.inTransaction {
            dao.insert(RecurringRuleMapper.toRow(entity))
            insertTags(entity)
        }
    }

    override suspend fun update(entity: RecurringRule) {
        runner.inTransaction {
            // The message names the kind only, never the id or any value.
            check(dao.update(RecurringRuleMapper.toRow(entity)) == 1) { "No stored $entityType to update" }
            dao.deleteTagsOf(entity.meta.id.value)
            insertTags(entity)
        }
    }

    override suspend fun allLive(): List<RecurringRule> = withTags(dao.allLive())

    override suspend fun rulesOfLoan(loanId: LoanId): List<RecurringRule> = withTags(dao.ofLoan(loanId.value))

    private suspend fun insertTags(rule: RecurringRule) {
        if (rule.tagIds.isNotEmpty()) {
            dao.insertTags(rule.tagIds.map { RecurringRuleTagEntity(rule.meta.id.value, it.value) })
        }
    }

    /** [rows] as rules, each with its tag ids read in one query (never one per rule). */
    private suspend fun withTags(rows: List<RecurringRuleEntity>): List<RecurringRule> {
        if (rows.isEmpty()) return emptyList()
        val tagsByRule = dao.tagsOf(rows.map { it.meta.id }).groupBy({ it.ruleId }, { TagId(it.tagId) })
        return rows.map { RecurringRuleMapper.toModel(it, tagsByRule[it.meta.id].orEmpty().toSet()) }
    }
}
