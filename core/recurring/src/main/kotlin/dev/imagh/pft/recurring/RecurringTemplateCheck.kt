package dev.imagh.pft.recurring

import dev.imagh.pft.ledger.account.AccountRepository
import dev.imagh.pft.ledger.category.CategoryKind
import dev.imagh.pft.ledger.category.CategoryRepository
import dev.imagh.pft.ledger.entity.LedgerEntity
import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.TagId
import dev.imagh.pft.ledger.tag.TagRepository
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.ledger.validation.Validation

/** The records a rule points at: what [RecurringTemplateCheck] looks at. */
internal data class RuleReferences(
    val accountId: AccountId,
    val toAccountId: AccountId?,
    val categoryId: CategoryId?,
    val tagIds: Set<TagId>,
)

internal fun RecurringRuleDraft.references() = RuleReferences(accountId, toAccountId, categoryId, tagIds)

internal fun RecurringRuleEdit.references() = RuleReferences(accountId, toAccountId, categoryId, tagIds)

internal fun RecurringRule.references() = RuleReferences(accountId, toAccountId, categoryId, tagIds)

/**
 * Checks the accounts, category and tags a rule points at (plan ED12), in two ways.
 *
 * - [requireNew] refuses a reference that is **new**: an account, destination or category must be live and
 *   unarchived (the category also of the type's kind), an added tag live and unarchived. A reference the rule
 *   already had may since have been archived or deleted and stays, so the user can fix one field at a time
 *   (ED11, as `TransactionLines` and `BudgetScopeCheck` do). A kept category is still read for its kind.
 * - [problems] is a read: which of a rule's references are unusable now, for the "Needs attention" fact.
 *
 * Public with `internal` operations so [RecurringService]'s public constructor can take it.
 *
 * @param accounts where accounts are read.
 * @param categories where categories are read.
 * @param tags where tags are read.
 */
class RecurringTemplateCheck(
    private val accounts: AccountRepository,
    private val categories: CategoryRepository,
    private val tags: TagRepository,
) {
    /**
     * Checks the references in [wanted] that are not already in [current] (null for a new rule: all of them).
     *
     * @throws LedgerError.NotFound for an unknown account, category or tag.
     * @throws LedgerError.Deleted for a deleted one.
     * @throws LedgerError.Archived for an archived one.
     * @throws LedgerError.KindMismatch for a category that is not of [type]'s kind.
     */
    internal suspend fun requireNew(
        type: TransactionType,
        wanted: RuleReferences,
        current: RuleReferences? = null,
    ) {
        if (wanted.accountId != current?.accountId) Validation.requireLive(accounts.get(wanted.accountId), ACCOUNT)
        if (wanted.toAccountId != null && wanted.toAccountId != current?.toAccountId) {
            Validation.requireLive(accounts.get(wanted.toAccountId), ACCOUNT)
        }
        wanted.categoryId?.let { requireCategory(type, it, changed = it != current?.categoryId) }
        // Sorted, so which error a bad tag set reports never depends on set order.
        for (id in (wanted.tagIds - current?.tagIds.orEmpty()).sortedBy { it.value }) {
            Validation.requireLive(tags.get(id), TAG)
        }
    }

    /**
     * The references of [rule] that cannot be used now: each deleted, archived or missing account,
     * destination, category and tag, once. Empty when the rule is fine. Reads only.
     */
    internal suspend fun problems(rule: RecurringRule): Set<TemplateProblem> =
        buildSet {
            addProblem(TemplateRecord.ACCOUNT, rule.accountId.value, accounts.get(rule.accountId))
            rule.toAccountId?.let { addProblem(TemplateRecord.DESTINATION, it.value, accounts.get(it)) }
            rule.categoryId?.let { addProblem(TemplateRecord.CATEGORY, it.value, categories.get(it)) }
            rule.tagIds.forEach { addProblem(TemplateRecord.TAG, it.value, tags.get(it)) }
        }

    /** Checks category [id] for a [type] rule: live if [changed], and always of the matching kind. */
    private suspend fun requireCategory(
        type: TransactionType,
        id: CategoryId,
        changed: Boolean,
    ) {
        val found = categories.get(id)
        val category =
            if (changed) {
                Validation.requireLive(found, CATEGORY)
            } else {
                found
                    ?: throw LedgerError.NotFound(CATEGORY)
            }
        if (category.kind != kindOf(type)) throw LedgerError.KindMismatch()
    }

    private companion object {
        /** The kinds of record, for errors (never a name). */
        const val ACCOUNT = "account"
        const val CATEGORY = "category"
        const val TAG = "tag"

        /** The category kind a [type] rule needs; a transfer has no category, so none matches. */
        fun kindOf(type: TransactionType): CategoryKind? =
            when (type) {
                TransactionType.EXPENSE -> CategoryKind.EXPENSE
                TransactionType.INCOME -> CategoryKind.INCOME
                TransactionType.TRANSFER -> null
            }
    }
}

/** Adds the problem [found] has, if any: missing, deleted (before archived) or archived. */
private fun MutableSet<TemplateProblem>.addProblem(
    record: TemplateRecord,
    id: String,
    found: LedgerEntity<*, *>?,
) {
    val state =
        when {
            found == null -> ProblemState.MISSING
            found.meta.isDeleted -> ProblemState.DELETED
            found.meta.isArchived -> ProblemState.ARCHIVED
            else -> return
        }
    add(TemplateProblem(record, id, state))
}
