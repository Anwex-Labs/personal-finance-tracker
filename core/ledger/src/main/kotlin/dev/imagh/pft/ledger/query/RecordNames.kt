package dev.imagh.pft.ledger.query

import dev.imagh.pft.ledger.account.AccountRepository
import dev.imagh.pft.ledger.category.CategoryRepository
import dev.imagh.pft.ledger.goal.GoalRepository
import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.GoalId
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.ids.TagId
import dev.imagh.pft.ledger.loan.LoanRepository
import dev.imagh.pft.ledger.tag.TagRepository

/**
 * The name of an account, category, tag, loan or goal by id, **whatever its state**: live, archived or deleted
 * (slice C D10).
 * It exists for the audit history, which names what a transaction once pointed at; a record deleted since the
 * entry was written must still read as its name, not as an id. The lists and pickers do not use it (they show
 * only what can be chosen now).
 *
 * Reads only: nothing is written, logged or put in an error. An id that was never stored has no name (null).
 *
 * @param accounts the account store.
 * @param categories the category store.
 * @param tags the tag store.
 * @param loans the loan store (slice F7a): a transaction's history names the loan it was linked to.
 * @param goals the goal store (slice G6b): a transaction's history names the goal it counted towards.
 */
class RecordNames(
    private val accounts: AccountRepository,
    private val categories: CategoryRepository,
    private val tags: TagRepository,
    private val loans: LoanRepository,
    private val goals: GoalRepository,
) {
    /** The name of account [id], or null if no such account was ever stored. */
    suspend fun account(id: AccountId): String? = accounts.get(id)?.name

    /** The name of category [id], or null if no such category was ever stored. */
    suspend fun category(id: CategoryId): String? = categories.get(id)?.name

    /** The name of tag [id], or null if no such tag was ever stored. */
    suspend fun tag(id: TagId): String? = tags.get(id)?.name

    /**
     * The display name of loan [id] (its name, else its lender), or null if no such loan was ever stored. A closed
     * or deleted loan still has its name.
     */
    suspend fun loan(id: LoanId): String? = loans.get(id)?.displayName

    /** The name of goal [id], or null if no such goal was ever stored. An archived or deleted goal still has it. */
    suspend fun goal(id: GoalId): String? = goals.get(id)?.name
}
