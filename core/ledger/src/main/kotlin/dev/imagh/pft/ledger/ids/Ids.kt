package dev.imagh.pft.ledger.ids

/**
 * An entity's identifier: a UUID in 36-character text form (UUIDv7 from [Uuid7], or a
 * deterministic one from [NameBasedId]).
 *
 * Every entity has its own `@JvmInline` id type so ids of different entities cannot be mixed up
 * at compile time (an `AccountId` cannot be passed where a `UserId` is expected). Slices add
 * their own id types next to the ones the foundation needs (`AccountId`, `TransactionId`, ...).
 */
interface EntityId {
    /** The id as stored: UUID text. */
    val value: String
}

/** Identifies a [dev.imagh.pft.ledger.identity.UserProfile] (a household member). */
@JvmInline
value class UserId(
    override val value: String,
) : EntityId {
    init {
        require(value.isNotBlank()) { "UserId must not be blank" }
    }
}

/** Identifies a [dev.imagh.pft.ledger.identity.Device] (one installation of the app). */
@JvmInline
value class DeviceId(
    override val value: String,
) : EntityId {
    init {
        require(value.isNotBlank()) { "DeviceId must not be blank" }
    }
}

/** Identifies one row of the audit trail. */
@JvmInline
value class AuditEntryId(
    override val value: String,
) : EntityId {
    init {
        require(value.isNotBlank()) { "AuditEntryId must not be blank" }
    }
}

/** Identifies an [dev.imagh.pft.ledger.account.Account]. */
@JvmInline
value class AccountId(
    override val value: String,
) : EntityId {
    init {
        require(value.isNotBlank()) { "AccountId must not be blank" }
    }
}

/** Identifies a [dev.imagh.pft.ledger.category.Category]. */
@JvmInline
value class CategoryId(
    override val value: String,
) : EntityId {
    init {
        require(value.isNotBlank()) { "CategoryId must not be blank" }
    }
}

/** Identifies a [dev.imagh.pft.ledger.tag.Tag]. */
@JvmInline
value class TagId(
    override val value: String,
) : EntityId {
    init {
        require(value.isNotBlank()) { "TagId must not be blank" }
    }
}

/** Identifies a [dev.imagh.pft.ledger.transaction.LedgerTransaction]. */
@JvmInline
value class TransactionId(
    override val value: String,
) : EntityId {
    init {
        require(value.isNotBlank()) { "TransactionId must not be blank" }
    }
}

/** Identifies a [dev.imagh.pft.ledger.transaction.TransactionLine] (one item of a transaction). */
@JvmInline
value class TransactionLineId(
    override val value: String,
) : EntityId {
    init {
        require(value.isNotBlank()) { "TransactionLineId must not be blank" }
    }
}

/** Identifies a budget (slice D): a spending limit over a scope, for a period type. */
@JvmInline
value class BudgetId(
    override val value: String,
) : EntityId {
    init {
        require(value.isNotBlank()) { "BudgetId must not be blank" }
    }
}

/** Identifies one revision of a budget's limit (slice D): the limit that applies from a date. */
@JvmInline
value class BudgetRevisionId(
    override val value: String,
) : EntityId {
    init {
        require(value.isNotBlank()) { "BudgetRevisionId must not be blank" }
    }
}

/** Identifies a [dev.imagh.pft.ledger.loan.Loan] (slice F): a borrowing repaid in monthly EMIs. */
@JvmInline
value class LoanId(
    override val value: String,
) : EntityId {
    init {
        require(value.isNotBlank()) { "LoanId must not be blank" }
    }
}

/** Identifies a [dev.imagh.pft.ledger.goal.Goal] (slice G): an amount the household is saving towards. */
@JvmInline
value class GoalId(
    override val value: String,
) : EntityId {
    init {
        require(value.isNotBlank()) { "GoalId must not be blank" }
    }
}

/** Identifies a recurring rule (slice E): a template and a schedule that generate transactions. */
@JvmInline
value class RecurringRuleId(
    override val value: String,
) : EntityId {
    init {
        require(value.isNotBlank()) { "RecurringRuleId must not be blank" }
    }
}

/**
 * Identifies one occurrence of a recurring rule (slice E): what became of one due date. Deterministic
 * (`NameBasedId`), so two devices that handle the same due date derive the same id.
 */
@JvmInline
value class OccurrenceId(
    override val value: String,
) : EntityId {
    init {
        require(value.isNotBlank()) { "OccurrenceId must not be blank" }
    }
}
