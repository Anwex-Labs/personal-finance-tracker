package dev.imagh.pft.app.log

import dev.imagh.pft.app.security.DbKeyUnavailable
import dev.imagh.pft.app.ui.startup.StartFailure
import java.time.Duration

/**
 * Something worth a log line, as a typed value that **cannot hold text** (PRD SEC-5, CLAUDE.md
 * §3.7). Every field of every subclass is an `Int`, `Long`, `Boolean`, an enum or a [Duration], so
 * there is nowhere to put an amount, a payee, a message, a name, a path or a token. `LogEventShapeTest`
 * enforces this by reflection, and [SafeLog] accepts nothing but a [LogEvent].
 *
 * Add a subclass only in the change that first emits it, and add a sample to `LogEventShapeTest`
 * (its exhaustive `when` fails to compile until you do).
 */
sealed interface LogEvent {
    /**
     * The line that is written: `<snake_case_name> key=VALUE ...`. The name and keys are fixed
     * lowercase identifiers; values are numbers or enum codes, so the whole line matches
     * `^[a-z_]+( [a-z_]+=[A-Z0-9_]+)*$`.
     */
    fun line(): String

    /** The encrypted database opened and migrated at [schemaVersion] in [took]. */
    data class DbOpened(
        val schemaVersion: Int,
        val took: Duration,
    ) : LogEvent {
        override fun line(): String =
            render("db_opened", "schema" to LogValue(schemaVersion), "ms" to LogValue(took.toMillis()))
    }

    /** The database key cannot be produced, for [reason]; the app fails closed. */
    data class DbKeyUnavailable(
        val reason: DbKeyUnavailable.Reason,
    ) : LogEvent {
        override fun line(): String = render("db_key_unavailable", "reason" to LogValue(reason))
    }

    /**
     * The stored identity is inconsistent (the current-device setting points at a device or user
     * that does not exist); the app fails closed instead of treating the database as new. It carries
     * no fields: nothing about the identity, not even its ids, is logged.
     */
    data object IdentityCorrupt : LogEvent {
        override fun line(): String = render("identity_corrupt")
    }

    /**
     * The start failed, so the app shows the fail-closed screen. [code] is all there is: not the exception, its
     * message, its class name or a path.
     */
    data class StartFailed(
        val code: StartFailure,
    ) : LogEvent {
        override fun line(): String = render("start_failed", "code" to LogValue(code))
    }

    /**
     * First-run setup finished: the user, the device and the current-device setting were saved. It
     * carries no fields, so neither the name nor the phone label (nor any id) can reach logcat.
     */
    data object SetupCompleted : LogEvent {
        override fun line(): String = render("setup_completed")
    }

    /**
     * First-run setup could not be saved (an unexpected failure; the user is asked to try again). It
     * carries no fields: not the exception, its message or its class name, and not the names typed.
     */
    data object SetupFailed : LogEvent {
        override fun line(): String = render("setup_failed")
    }

    /**
     * A list action ([action]: archive, unarchive, delete, restore or reorder) on a [kind] of record failed
     * unexpectedly; the list is left as it was and the user is asked to try again. Enums only (SEC-5).
     */
    data class EntityActionFailed(
        val kind: EntityKind,
        val action: EntityAction,
    ) : LogEvent {
        override fun line(): String =
            render("entity_action_failed", "kind" to LogValue(kind), "action" to LogValue(action))
    }

    /**
     * Saving a [kind] of record from its create or edit form, or a setting from the Settings screen, failed
     * unexpectedly; the screen keeps what it had and asks the user to try again. Enum only: not the exception,
     * and never a name, an identifier, a value or an amount (SEC-5). First emitted by the account form.
     */
    data class EntitySaveFailed(
        val kind: EntityKind,
    ) : LogEvent {
        override fun line(): String = render("entity_save_failed", "kind" to LogValue(kind))
    }

    /**
     * A foreground catch-up of recurring rules finished in [took]: it made [created] transactions (AUTO),
     * [pending] waiting dates (ask first) and [blocked] dates the ledger refused, and [failedRules] rules
     * failed and will be retried at the next start. Counts and a duration only: never a rule, a name, an
     * amount or a date (SEC-5).
     */
    data class RecurringCatchUpRan(
        val created: Int,
        val pending: Int,
        val blocked: Int,
        val failedRules: Int,
        val took: Duration,
    ) : LogEvent {
        override fun line(): String =
            render(
                "recurring_catch_up_ran",
                "created" to LogValue(created),
                "pending" to LogValue(pending),
                "blocked" to LogValue(blocked),
                "failed_rules" to LogValue(failedRules),
                "ms" to LogValue(took.toMillis()),
            )
    }

    /**
     * A foreground catch-up failed outside its per-rule boundary (reading the rules, for example); nothing
     * more was attempted and the next start tries again. It carries no fields: not the exception, and no
     * rule, amount or date.
     */
    data object RecurringCatchUpFailed : LogEvent {
        override fun line(): String = render("recurring_catch_up_failed")
    }
}

/**
 * The kind of record an entity log event is about. An entry is added with the screen that first
 * emits an event for it.
 */
enum class EntityKind {
    /** An account. */
    ACCOUNT,

    /** A category or sub-category. */
    CATEGORY,

    /** A tag. */
    TAG,

    /** A transaction: an expense, an income or a transfer (slice C). */
    TRANSACTION,

    /** A budget (slice D, first emitted by the Budgets tab's list actions). */
    BUDGET,

    /** A recurring rule or subscription, or one of its dates (slice E, the Recurring screen's confirm sheet). */
    RECURRING_RULE,

    /** A loan (slice F, first emitted by the loan form's failed save). */
    LOAN,

    /** A savings goal (slice G, first emitted by the goal form's failed save). */
    GOAL,

    /** An app setting (slice H, first emitted by the Settings screen's failed "Lock after" save). */
    SETTING,
}

/**
 * The list action an [LogEvent.EntityActionFailed] is about. An entry is added only when something
 * emits it.
 */
enum class EntityAction {
    /** Hide a record from new entries, keeping it in the archived section. */
    ARCHIVE,

    /** Make an archived record active again. */
    UNARCHIVE,

    /** Delete a record (a tombstone). */
    DELETE,

    /** Undo a delete. */
    RESTORE,

    /** Move a category up or down among its siblings. */
    REORDER,

    /** Mark a transaction as confirmed by the user (slice C C5a). */
    VERIFY,

    /** Show a budget on Home, or remove it from there (slice D D4d). */
    PIN_TO_HOME,

    /** Accept a recurring date as a transaction (slice E E4b). */
    CONFIRM,

    /** Decline a recurring date (slice E E4b). */
    SKIP,

    /** Put a recurring rule on hold (slice E E4d). */
    PAUSE,

    /** Start a paused or cancelled recurring rule again (slice E E4d). */
    RESUME,

    /** Stop a recurring rule for good (slice E E4d). */
    CANCEL,

    /** Close a loan: it leaves the open list and its EMI schedule stops (slice F F6c). */
    CLOSE,

    /** Open a closed loan again, resuming its EMI schedule (slice F F6c). */
    REOPEN,

    /** Make an expense an EMI of a loan, from the transaction's detail (slice F F7a). */
    LINK_LOAN,

    /** Clear a transaction's link to a loan, an EMI's or a converted purchase's (slice F F7a). */
    UNLINK_LOAN,

    /** Mark a purchase as converted into a loan's EMIs (slice F F7a). */
    CONVERT,

    /** Make a transaction a contribution to a goal, from the transaction's detail (slice G G6b). */
    LINK_GOAL,

    /** Stop a transaction being a goal contribution (slice G G6b). */
    UNLINK_GOAL,
}

/**
 * Renders `name k=v k=v`. Private to this file so only [LogEvent] subclasses can format a line.
 * Values are numbers or enum codes, never text: the type [Any] is not accepted, so a `String` does
 * not compile.
 */
private fun render(
    name: String,
    vararg fields: Pair<String, LogValue>,
): String = (listOf(name) + fields.map { (key, value) -> "$key=${value.text}" }).joinToString(" ")

/** A log value: a number or an enum code, the only things a line may carry. */
@JvmInline
private value class LogValue private constructor(
    val text: String,
) {
    constructor(number: Number) : this(number.toString())
    constructor(code: Enum<*>) : this(code.name)
}
