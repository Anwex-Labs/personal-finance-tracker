package dev.imagh.pft.app.ui.recurring

import dev.imagh.pft.app.ui.common.FieldError
import dev.imagh.pft.app.ui.common.FieldState
import dev.imagh.pft.app.ui.transactions.NameLookups
import dev.imagh.pft.ledger.account.Account
import dev.imagh.pft.ledger.category.Category
import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.TagId
import dev.imagh.pft.ledger.tag.TagLists
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.recurring.RuleKind
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.schedule.Frequency
import java.time.LocalDate

/**
 * What the pickers offer, read once when the form opens.
 *
 * @property accounts the accounts a new choice can be made from: active ones only, in the account service's order.
 * @property expenseCategories the categories an expense can take (live, unarchived, not under an archived parent).
 * @property incomeCategories the same for an income.
 * @property tags the tags: active ones are offered, an archived one only where the rule already has it.
 */
internal data class RecurringEditChoices(
    val accounts: List<Account> = emptyList(),
    val expenseCategories: List<Category> = emptyList(),
    val incomeCategories: List<Category> = emptyList(),
    val tags: TagLists = TagLists(emptyList(), emptyList()),
)

/** How a rule ends: a rule ends on a date **or** after a number of times, never both (plan §12 Q13). */
internal enum class RecurringEnds {
    /** It never ends. */
    NEVER,

    /** It ends on [RecurringEditUiState.endsOn]. */
    ON_DATE,

    /** It ends after [RecurringEditUiState.count] dates. */
    AFTER_COUNT,
}

/**
 * Everything the recurring rule form shows (plan ED17).
 *
 * **Create-only fields** (fixed once the rule exists, plan §12 Q1): [kind], [type], [every], [frequency] and
 * [startsOn]. While [editing] a change to one does nothing and the screen draws them as read-only facts. Everything
 * else stays editable.
 *
 * @property editing true when an existing rule is edited, false when one is created.
 * @property loaded false until the pickers' lists (and the rule being edited) have been read, so nothing is drawn
 *   and no "not found" is said before the answer is known.
 * @property notFound true when the rule asked for does not exist, was deleted, or the id was not an id at all (an
 *   untrusted navigation argument), or vanished while the form was open; the route then leaves the screen.
 * @property kind repeating or subscription. A subscription is always an expense and its [name] is the provider.
 * @property type expense, income or transfer; fixed to expense for a subscription.
 * @property name the name as typed (the provider for a subscription), with its error.
 * @property amount the amount in rupees as typed, with its error.
 * @property accountId the account the money leaves (expense, transfer) or arrives in (income); null until chosen.
 * @property accountError why the account is refused, or null.
 * @property toAccountId a transfer's destination; always null for any other type.
 * @property toAccountError why the destination is refused, or null.
 * @property categoryId the category of the generated item; always null for a transfer.
 * @property categoryError why the category is refused, or null.
 * @property tagIds the tags on the generated item.
 * @property tagsError why a tag is refused, or null.
 * @property every the "Every" number as typed (ASCII digits 1 to 99), with its error; "1" by default.
 * @property frequency the unit of "Every": days, weeks, months (default) or years.
 * @property startsOn the first due date; null until [loaded], then today by default.
 * @property startsError why the first date is refused, or null.
 * @property ends how the rule ends.
 * @property endsOn the last day a date may fall on; set exactly when [ends] is [RecurringEnds.ON_DATE].
 * @property endsError why [endsOn] is refused (before the first date), or null.
 * @property count how many times the rule repeats, as typed (ASCII digits 1 to 1 200), with its error; used only
 *   when [ends] is [RecurringEnds.AFTER_COUNT].
 * @property mode what happens when a date falls due: "Ask me first" ([RuleMode.CONFIRM], the default, plan §12 Q4)
 *   or "Add automatically".
 * @property choices what the pickers offer.
 * @property names the names of every account, category and tag the form can show, archived ones included.
 * @property today the day the defaults were worked out for (the clock's zone); null until [loaded].
 * @property saving true from a valid Save until the save finishes; the screen disables Save.
 * @property saved true once the rule is saved; the route then leaves the screen.
 * @property saveFailed true after an unexpected failure to save: the screen shows a fixed "try again" message,
 *   cleared by editing a field or submitting again; the typed text is kept.
 */
internal data class RecurringEditUiState(
    val editing: Boolean = false,
    val loaded: Boolean = false,
    val notFound: Boolean = false,
    val kind: RuleKind = RuleKind.RECURRING,
    val type: TransactionType = TransactionType.EXPENSE,
    val name: FieldState = FieldState(),
    val amount: FieldState = FieldState(),
    val accountId: AccountId? = null,
    val accountError: FieldError? = null,
    val toAccountId: AccountId? = null,
    val toAccountError: FieldError? = null,
    val categoryId: CategoryId? = null,
    val categoryError: FieldError? = null,
    val tagIds: Set<TagId> = emptySet(),
    val tagsError: FieldError? = null,
    val every: FieldState = FieldState(DEFAULT_EVERY),
    val frequency: Frequency = Frequency.MONTHLY,
    val startsOn: LocalDate? = null,
    val startsError: FieldError? = null,
    val ends: RecurringEnds = RecurringEnds.NEVER,
    val endsOn: LocalDate? = null,
    val endsError: FieldError? = null,
    val count: FieldState = FieldState(),
    val mode: RuleMode = RuleMode.CONFIRM,
    val choices: RecurringEditChoices = RecurringEditChoices(),
    val names: NameLookups = NameLookups(emptyMap(), emptyMap(), emptyMap()),
    val today: LocalDate? = null,
    val saving: Boolean = false,
    val saved: Boolean = false,
    val saveFailed: Boolean = false,
) {
    /** True for a subscription: the screen labels the name "Provider" and offers no type. */
    val isSubscription: Boolean get() = kind == RuleKind.SUBSCRIPTION

    /** True for a transfer: the screen offers "To account" and no category. */
    val isTransfer: Boolean get() = type == TransactionType.TRANSFER

    internal companion object {
        /** The "Every" a new rule starts with. */
        const val DEFAULT_EVERY = "1"
    }
}

/**
 * One edit of the form, the single entry point of [RecurringEditViewModel.onChange] (a form this wide would
 * otherwise pass detekt's function limit with one handler per field). A change to a create-only field is ignored
 * while editing.
 */
internal sealed interface RecurringEditChange {
    /** Repeating or subscription was chosen. Create only. */
    data class Kind(
        val kind: RuleKind,
    ) : RecurringEditChange

    /** Expense, income or transfer was chosen. Create only; ignored for a subscription. */
    data class Type(
        val type: TransactionType,
    ) : RecurringEditChange

    /** The name (provider) field was edited to [text]. */
    data class Name(
        val text: String,
    ) : RecurringEditChange

    /** The amount field was edited to [text]. */
    data class Amount(
        val text: String,
    ) : RecurringEditChange

    /** An account was picked. */
    data class Account(
        val id: AccountId,
    ) : RecurringEditChange

    /** A transfer's destination was picked; ignored for any other type. */
    data class ToAccount(
        val id: AccountId,
    ) : RecurringEditChange

    /** A category was picked, or none ([id] null); ignored for a transfer. */
    data class Category(
        val id: CategoryId?,
    ) : RecurringEditChange

    /** The tags changed to [ids]. */
    data class Tags(
        val ids: Set<TagId>,
    ) : RecurringEditChange

    /** The "Every" field was edited to [text]. Create only. */
    data class Every(
        val text: String,
    ) : RecurringEditChange

    /** A unit of "Every" was chosen. Create only. */
    data class EveryUnit(
        val frequency: Frequency,
    ) : RecurringEditChange

    /** "First due on" was picked. Create only. */
    data class Starts(
        val date: LocalDate,
    ) : RecurringEditChange

    /** Never, on a date or after a number of times was chosen. */
    data class Ends(
        val ends: RecurringEnds,
    ) : RecurringEditChange

    /** "Ends on" was picked. */
    data class EndsOn(
        val date: LocalDate,
    ) : RecurringEditChange

    /** The count field was edited to [text]. */
    data class Count(
        val text: String,
    ) : RecurringEditChange

    /** "When due" was chosen. */
    data class Mode(
        val mode: RuleMode,
    ) : RecurringEditChange
}
