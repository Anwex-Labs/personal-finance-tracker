package dev.imagh.pft.app.ui.nav

import android.net.Uri
import dev.imagh.pft.app.ui.recurring.RuleEditTarget
import dev.imagh.pft.ledger.category.CategoryKind
import dev.imagh.pft.ledger.transaction.TransactionType

/**
 * The navigation routes, as plain strings (plan decision D3): Navigation 2.8's type-safe routes need
 * the kotlinx-serialization compiler plugin, which the project does not use. A route carries an
 * argument only where an entity is edited, and then only its **id** (never a name or an amount): the
 * receiving ViewModel treats it as untrusted text (plan D13). The debug-only design catalogue route
 * lives in `src/debug` and is not listed here.
 */
object Routes {
    /**
     * The nested graph that holds every screen once an identity exists: the tab graphs, and (from
     * slice C) the screens several tabs reach. The root graph starts on [SETUP] or here.
     */
    const val MAIN = "main"

    /** The Home tab's graph: [HOME] and the debug design catalogue. */
    const val HOME_TAB = "home_tab"

    /** The Transactions tab's graph: [TRANSACTIONS] (later the screens only this tab reaches). */
    const val TRANSACTIONS_TAB = "transactions_tab"

    /** The Budgets tab's graph: [BUDGETS], the budget form and the budget detail. */
    const val BUDGETS_TAB = "budgets_tab"

    /** The Accounts tab's graph: [ACCOUNTS] and the account form. */
    const val ACCOUNTS_TAB = "accounts_tab"

    /** The More tab's graph: [MORE], the categories and tags lists and their forms. */
    const val MORE_TAB = "more_tab"

    /** First-run setup: shown only while no identity exists; popped off the back stack on completion. */
    const val SETUP = "setup"

    /** Home, the Home tab's root: where every later launch starts, and where Back leaves the app. */
    const val HOME = "home"

    /** More, the More tab's root: the entry point to the lists that are not tabs of their own. */
    const val MORE = "more"

    /** The month list with its month strip and totals, the Transactions tab's root. */
    const val TRANSACTIONS = "transactions"

    /** The budgets list, the Budgets tab's root. */
    const val BUDGETS = "budgets"

    /** The accounts list, the Accounts tab's root. */
    const val ACCOUNTS = "accounts"

    /** The categories list, opened from More. */
    const val CATEGORIES = "categories"

    /** The tags list, opened from More. */
    const val TAGS = "tags"

    /**
     * The transaction search, opened from the Transactions tab's header. A direct child of [MAIN], so the tab bar is
     * hidden on it (slice C D7); it takes no argument (the typed text is never in a route).
     */
    const val SEARCH = "search"

    /**
     * The recurring rules and subscriptions list (slice E E4b, plan ED15). A direct child of [MAIN], so More and Home
     * can both push it; it is not a tab, so the tab bar is hidden on it. It takes no argument.
     */
    const val RECURRING = "recurring"

    /**
     * The loans list (slice F6a, plan FD13). A direct child of [MAIN] beside [RECURRING], so More (and later the
     * transaction detail and Recurring) can push it; it is not a tab, so the tab bar is hidden on it. It takes no
     * argument. A loan's detail is [LOAN_DETAIL].
     */
    const val LOANS = "loans"

    /**
     * The goals list (slice G5a, plan GD12). A direct child of [MAIN] beside [LOANS]; it is not a tab, so the tab bar
     * is hidden on it. It takes no argument.
     */
    const val GOALS = "goals"

    /**
     * Settings (slice H1c, plan HD7). A direct child of [MAIN], opened from More; it is not a tab, so the tab bar is
     * hidden on it. It takes no argument.
     */
    const val SETTINGS = "settings"

    /**
     * The diagnostics screen (slice H2c, plan HD9), opened from Settings. A direct child of [MAIN], so the tab bar
     * stays hidden on it and Back returns to Settings. It takes no argument.
     */
    const val DIAGNOSTICS = "settings/diagnostics"

    /** The argument name of an entity's id in the edit routes. */
    const val ARG_ID = "id"

    /** The argument name of a new sub-category's parent id in the category form's route. */
    const val ARG_PARENT = "parent"

    /** The argument name of a new category's kind (an enum name) in the category form's route. */
    const val ARG_KIND = "kind"

    /**
     * One budget's detail, a destination of the Budgets tab's graph (slice D D4d, plan BD13). The `id` argument is
     * untrusted text, judged by the ViewModel. Build it with [budgetDetail].
     */
    const val BUDGET_DETAIL = "$BUDGET_DETAIL_BASE?$ARG_ID={$ARG_ID}"

    /** The budget form: create when no id is given, edit when `id` is a budget's id. Build it with [budgetEdit]. */
    const val BUDGET_EDIT = "$BUDGET_EDIT_BASE?$ARG_ID={$ARG_ID}"

    /**
     * One recurring rule's detail, a direct child of [MAIN] (slice E E4d). The `id` argument is untrusted text, judged
     * by the ViewModel. Build it with [recurringDetail].
     */
    const val RECURRING_DETAIL = "$RECURRING_DETAIL_BASE?$ARG_ID={$ARG_ID}"

    /** The recurring rule form: create when no id is given, edit when `id` is a rule's id (slice E E4c). */
    const val RECURRING_EDIT = "$RECURRING_EDIT_BASE?$ARG_ID={$ARG_ID}"

    /**
     * One loan's detail (slice F6c, plan FD13), a direct child of [MAIN] beside [LOANS]. The `id` argument is untrusted
     * text, judged by the ViewModel. Build it with [loanDetail].
     */
    const val LOAN_DETAIL = "$LOAN_DETAIL_BASE?$ARG_ID={$ARG_ID}"

    /** The argument name of the loan form's "only give this loan an EMI schedule" flag (`1`) in its route. */
    const val ARG_SCHEDULE = "schedule"

    /** The argument name of the loan form's purchase to convert (a transaction's id) in its route (F7a). */
    const val ARG_CONVERT = "convert"

    /**
     * The loan form (slice F6b): create when no `id` is given, edit when `id` is a loan's id; `schedule=1` opens an
     * existing loan only to give it an EMI schedule (F6c); `convert=<transactionId>` opens a **new** loan prefilled
     * from that purchase, which Save then marks converted (F7a). A direct child of [MAIN] beside [LOANS]. Build it
     * with [loanEdit]; the `id`, the flag and the purchase are untrusted text the form's route and ViewModel judge.
     */
    const val LOAN_EDIT = "$LOAN_EDIT_BASE?$ARG_ID={$ARG_ID}&$ARG_SCHEDULE={$ARG_SCHEDULE}&$ARG_CONVERT={$ARG_CONVERT}"

    /**
     * The goal form (slice G5b, plan GD12): creates a goal without an `id`, edits goal `id` with one. The argument is
     * untrusted text, judged by the ViewModel. Build it with [goalEdit].
     */
    const val GOAL_EDIT = "$GOAL_EDIT_BASE?$ARG_ID={$ARG_ID}"

    /**
     * One goal's detail (slice G5c, plan GD12), a direct child of [MAIN] beside [GOALS]. The `id` argument is untrusted
     * text, judged by the ViewModel. Build it with [goalDetail].
     */
    const val GOAL_DETAIL = "$GOAL_DETAIL_BASE?$ARG_ID={$ARG_ID}"

    /** The account form: create when no id is given, edit when `id` is an account's id. Build it with [accountEdit]. */
    const val ACCOUNT_EDIT = "$ACCOUNT_EDIT_BASE?$ARG_ID={$ARG_ID}"

    /** The tag form: create when no id is given, edit when `id` is a tag's id. Build it with [tagEdit]. */
    const val TAG_EDIT = "$TAG_EDIT_BASE?$ARG_ID={$ARG_ID}"

    /**
     * The category form: create when no `id` is given (with the new category's `kind`, and a `parent` for a
     * sub-category), edit when `id` is a category's id. Build it with [categoryEdit].
     */
    const val CATEGORY_EDIT = "$CATEGORY_EDIT_BASE?$ARG_ID={$ARG_ID}&$ARG_PARENT={$ARG_PARENT}&$ARG_KIND={$ARG_KIND}"

    /** The argument name of a new transaction's preset type (an enum name) in the transaction form's route. */
    const val ARG_TYPE = "type"

    /** The argument name of the transaction form's "open split into items" flag (`true`) in its route. */
    const val ARG_SPLIT = "split"

    /**
     * The transaction form: create when no `id` is given (with an optional preset `type`: `EXPENSE`, `INCOME`
     * or `TRANSFER`), edit when `id` is a transaction's id; `split=true` opens it with its items section. Build it
     * with [transactionEdit]. A direct child of [MAIN], so any tab can push it (slice C D7).
     */
    const val TRANSACTION_EDIT =
        "$TRANSACTION_EDIT_BASE?$ARG_ID={$ARG_ID}&$ARG_TYPE={$ARG_TYPE}&$ARG_SPLIT={$ARG_SPLIT}"

    /**
     * The transaction detail: `id` is a transaction's id (a transfer: either leg's). A direct child of [MAIN], so any
     * tab can push it and the tab bar is hidden on it (slice C D7). Build it with [transactionDetail].
     */
    const val TRANSACTION_DETAIL = "$TRANSACTION_DETAIL_BASE?$ARG_ID={$ARG_ID}"

    /** The route that opens the detail of transaction [id], encoded (the id is untrusted text at the other end). */
    fun transactionDetail(id: String): String = "$TRANSACTION_DETAIL_BASE?$ARG_ID=${Uri.encode(id)}"

    /**
     * The route that opens the transaction form, with only the arguments given, each encoded: for transaction
     * [id] (for a transfer, either leg's id), or for a new one preset to [type] (Expense when omitted). The
     * preset is ignored when [id] is given. With [split] the form opens with its items section.
     */
    fun transactionEdit(
        id: String? = null,
        type: TransactionType? = null,
        split: Boolean = false,
    ): String {
        val arguments =
            listOfNotNull(
                id?.let { ARG_ID to it },
                type?.let { ARG_TYPE to it.name },
                if (split) ARG_SPLIT to "true" else null,
            )
        if (arguments.isEmpty()) return TRANSACTION_EDIT_BASE
        return arguments.joinToString("&", "$TRANSACTION_EDIT_BASE?") { (name, value) -> "$name=${Uri.encode(value)}" }
    }

    /**
     * The route that opens the category form, with only the arguments given, each encoded: for category
     * [id], or for a new category of [kind] (Expense when omitted) under [parent].
     */
    fun categoryEdit(
        id: String? = null,
        parent: String? = null,
        kind: CategoryKind? = null,
    ): String {
        val arguments =
            listOfNotNull(id?.let { ARG_ID to it }, parent?.let { ARG_PARENT to it }, kind?.let { ARG_KIND to it.name })
        if (arguments.isEmpty()) return CATEGORY_EDIT_BASE
        return arguments.joinToString("&", "$CATEGORY_EDIT_BASE?") { (name, value) -> "$name=${Uri.encode(value)}" }
    }

    /** The route that opens the detail of budget [id]. */
    fun budgetDetail(id: String): String = "$BUDGET_DETAIL_BASE?$ARG_ID=${Uri.encode(id)}"

    /** The route that opens the budget form: for a new budget when [id] is null, else for budget [id]. */
    fun budgetEdit(id: String? = null): String =
        if (id == null) BUDGET_EDIT_BASE else "$BUDGET_EDIT_BASE?$ARG_ID=${Uri.encode(id)}"

    /** The route that opens the detail of recurring rule [id], encoded (the id is untrusted text at the other end). */
    fun recurringDetail(id: String): String = "$RECURRING_DETAIL_BASE?$ARG_ID=${Uri.encode(id)}"

    /** The route that opens the recurring rule form: for a new rule when [id] is null, else for rule [id]. */
    fun recurringEdit(id: String? = null): String =
        if (id == null) RECURRING_EDIT_BASE else "$RECURRING_EDIT_BASE?$ARG_ID=${Uri.encode(id)}"

    /** The route that opens the account form: for a new account when [id] is null, else for account [id]. */
    fun accountEdit(id: String? = null): String =
        if (id == null) ACCOUNT_EDIT_BASE else "$ACCOUNT_EDIT_BASE?$ARG_ID=${Uri.encode(id)}"

    /** The route that opens the tag form: for a new tag when [id] is null, else for tag [id]. */
    fun tagEdit(id: String? = null): String =
        if (id == null) TAG_EDIT_BASE else "$TAG_EDIT_BASE?$ARG_ID=${Uri.encode(id)}"
}

/**
 * The route that opens the detail of loan [id], encoded (the id is untrusted text at the other end). Top level, not in
 * [Routes], whose function count is at detekt's limit.
 */
internal fun loanDetail(id: String): String = "$LOAN_DETAIL_BASE?${Routes.ARG_ID}=${Uri.encode(id)}"

/** The route that opens the goal form: for a new goal when [id] is null, else for goal [id] (encoded). */
internal fun goalEdit(id: String? = null): String =
    if (id == null) GOAL_EDIT_BASE else "$GOAL_EDIT_BASE?${Routes.ARG_ID}=${Uri.encode(id)}"

/**
 * Where "Edit rule" goes for [target]: the loan form for an EMI rule (its loan owns it, plan FD9), else the rule form.
 * The one place the choice is made for the Recurring list and Home.
 */
internal fun ruleEditorRoute(target: RuleEditTarget): String =
    target.loanId?.let { loanEdit(it.value) } ?: Routes.recurringEdit(target.ruleId.value)

/**
 * The route that opens the loan form: for a new loan when [id] is null, else for loan [id]; with [schedule] the
 * form opens only to give loan [id] an EMI schedule (ignored without an id). With [convert] (a transaction's id) and
 * no [id], the new loan is prefilled from that purchase and converts it; a loan being edited never converts, so
 * [convert] is dropped when [id] is given.
 */
internal fun loanEdit(
    id: String? = null,
    schedule: Boolean = false,
    convert: String? = null,
): String =
    when {
        id == null && convert != null -> "$LOAN_EDIT_BASE?${Routes.ARG_CONVERT}=${Uri.encode(convert)}"
        id == null -> LOAN_EDIT_BASE
        schedule -> "$LOAN_EDIT_BASE?${Routes.ARG_ID}=${Uri.encode(id)}&${Routes.ARG_SCHEDULE}=$SCHEDULE_ON"
        else -> "$LOAN_EDIT_BASE?${Routes.ARG_ID}=${Uri.encode(id)}"
    }

/** The budget detail's path without its argument; the one place it is written. */
private const val BUDGET_DETAIL_BASE = "budgets/detail"

/** The budget form's path without its argument; the one place it is written. */
private const val BUDGET_EDIT_BASE = "budgets/edit"

/** The recurring rule detail's path without its argument; the one place it is written. */
private const val RECURRING_DETAIL_BASE = "recurring/detail"

/** The recurring rule form's path without its argument; the one place it is written. */
private const val RECURRING_EDIT_BASE = "recurring/edit"

/** The loan detail's path without its argument; the one place it is written. */
private const val LOAN_DETAIL_BASE = "loans/detail"

/** The loan form's path without its arguments; the one place it is written. */
private const val LOAN_EDIT_BASE = "loans/edit"

/** The goal detail's path without its argument; the one place it is written. */
private const val GOAL_DETAIL_BASE = "goals/detail"

/** The goal form's path without its argument; the one place it is written. */
private const val GOAL_EDIT_BASE = "goals/edit"

/** The only value of [Routes.ARG_SCHEDULE] that turns schedule mode on. */
internal const val SCHEDULE_ON = "1"

/** The account form's path without its argument; the one place it is written. */
private const val ACCOUNT_EDIT_BASE = "accounts/edit"

/** The category form's path without its arguments; the one place it is written. */
private const val CATEGORY_EDIT_BASE = "categories/edit"

/** The transaction form's path without its arguments; the one place it is written. */
private const val TRANSACTION_EDIT_BASE = "transactions/edit"

/** The transaction detail's path without its argument; the one place it is written. */
private const val TRANSACTION_DETAIL_BASE = "transactions/detail"

/** The tag form's path without its argument; the one place it is written. */
private const val TAG_EDIT_BASE = "tags/edit"

/** The route that opens the detail of goal [id], encoded (the id is untrusted text at the other end). */
internal fun goalDetail(id: String): String = "$GOAL_DETAIL_BASE?${Routes.ARG_ID}=${Uri.encode(id)}"
