package dev.imagh.pft.app.testing

import dev.imagh.pft.budget.Budget
import dev.imagh.pft.budget.BudgetCounting
import dev.imagh.pft.budget.BudgetRevision
import dev.imagh.pft.budget.BudgetScope
import dev.imagh.pft.budget.period.BudgetSchedule
import dev.imagh.pft.budget.period.PeriodType
import dev.imagh.pft.ledger.account.Account
import dev.imagh.pft.ledger.account.AccountType
import dev.imagh.pft.ledger.category.Category
import dev.imagh.pft.ledger.category.CategoryColour
import dev.imagh.pft.ledger.category.CategoryIcon
import dev.imagh.pft.ledger.category.CategoryKind
import dev.imagh.pft.ledger.category.SystemCategory
import dev.imagh.pft.ledger.entity.Auditable
import dev.imagh.pft.ledger.entity.EntityMeta
import dev.imagh.pft.ledger.goal.Goal
import dev.imagh.pft.ledger.identity.Device
import dev.imagh.pft.ledger.identity.UserProfile
import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.ids.BudgetId
import dev.imagh.pft.ledger.ids.BudgetRevisionId
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.DeviceId
import dev.imagh.pft.ledger.ids.GoalId
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.ids.OccurrenceId
import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.ledger.ids.TagId
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.ledger.ids.TransactionLineId
import dev.imagh.pft.ledger.ids.UserId
import dev.imagh.pft.ledger.loan.Loan
import dev.imagh.pft.ledger.settings.AppSetting
import dev.imagh.pft.ledger.tag.Tag
import dev.imagh.pft.ledger.transaction.Direction
import dev.imagh.pft.ledger.transaction.LedgerTransaction
import dev.imagh.pft.ledger.transaction.TransactionLine
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.TxnSource
import dev.imagh.pft.ledger.transaction.TxnState
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.Occurrence
import dev.imagh.pft.recurring.OccurrenceState
import dev.imagh.pft.recurring.RecurringRule
import dev.imagh.pft.recurring.RuleKind
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.RuleStatus
import dev.imagh.pft.recurring.schedule.Frequency
import java.time.Instant
import java.time.LocalDate

/**
 * One table in the audit-columns check: the table, a **fully populated** sample entity of the
 * model stored in it, and the reviewed list of its columns that are deliberately not audited.
 *
 * @param nonAudited columns that are not in `auditFields()` on purpose (the table's own key when it
 *   is not `id`, a denormalised sort key, a join table's second key...). Each needs a reason at the
 *   registration site, and a reviewer approves every new entry.
 * @param keysStoredIn audited keys that have no column in [table] because the value is held in another
 *   table, as audited key to that table's name (a line's `tag_ids` is held in `transaction_line_tag`).
 *   [AuditColumnsCheck] accepts each only when that table exists and is in
 *   [AuditedTables.notEntityTables], and the sample audits the key.
 */
class AuditedTable(
    val table: String,
    val sample: Auditable,
    val nonAudited: Set<String> = emptySet(),
    val keysStoredIn: Map<String, String> = emptyMap(),
)

/**
 * The registry the audit-columns check runs over. **Every slice that adds an entity table adds a
 * line here** (B1: `account`, and so on), with a fully populated sample; the check fails for a table
 * that is neither registered nor in [notEntityTables].
 */
object AuditedTables {
    private val at: Instant = Instant.parse("2026-11-01T10:00:00Z")
    private val meta =
        EntityMeta(SampleId("s-1"), at, at, UserId("user-1"), DeviceId("device-1"))

    /** Every entity table, with a fully populated sample. */
    val all: List<AuditedTable> =
        listOf(
            AuditedTable("user_profile", UserProfile(UserId("user-1"), "Akash")),
            AuditedTable("device", Device(DeviceId("device-1"), UserId("user-1"), "Pixel 8")),
            // `key` is the setting's identifier (its auditId), not an audited value; `updated_at` is
            // a meta column and the audit entry's own timestamp covers it.
            AuditedTable("app_setting", AppSetting("auto_lock_seconds", "60", at), nonAudited = setOf("key")),
            // `currency` is always INR and not part of the model (plan D4): the mapper writes it and fails
            // closed on anything else, so there is no value to audit.
            AuditedTable(
                "account",
                Account(
                    EntityMeta(AccountId("acc-1"), at, at, UserId("user-1"), DeviceId("device-1")),
                    "HDFC Savings",
                    AccountType.BANK,
                    Paise(-250_000),
                    "1234",
                    "HDFC",
                ),
                nonAudited = setOf("currency"),
            ),
            // Every column of `category` is audited, none allowlisted. The sample sets every optional
            // field (parent, icon, system key) so a column that were audited only when set cannot hide.
            AuditedTable(
                "category",
                Category(
                    EntityMeta(CategoryId("cat-1"), at, at, UserId("user-1"), DeviceId("device-1")),
                    parentId = CategoryId("cat-0"),
                    kind = CategoryKind.EXPENSE,
                    name = "Groceries",
                    colour = CategoryColour.CORAL,
                    iconKey = CategoryIcon.Symbol("grocery"),
                    sortOrder = 2,
                    systemKey = SystemCategory.LOAN_EMI,
                ),
            ),
            // The one business column of `tag` is its name, audited; no allowlist entry.
            AuditedTable(
                "tag",
                Tag(EntityMeta(TagId("tag-1"), at, at, UserId("user-1"), DeviceId("device-1")), "Travel"),
            ),
            // Every column of `ledger_transaction` is audited, none allowlisted. The sample sets every
            // optional field a transaction like it can hold (it is an incoming leg so that `goal_id` can be
            // set), so a column that were audited only when set cannot hide. It has no category
            // or tag column: classification lives on its lines. `budget_ids` has no column either: the
            // assignments are rows of `budget_transaction`, a listed non-entity table, audited as the sorted
            // ids joined with `,` (plan BD16).
            AuditedTable(
                "ledger_transaction",
                LedgerTransaction(
                    EntityMeta(TransactionId("txn-1"), at, at, UserId("user-1"), DeviceId("device-1")),
                    type = TransactionType.TRANSFER,
                    direction = Direction.IN,
                    amount = Paise(123_450),
                    occurredAt = at,
                    accountId = AccountId("acc-1"),
                    title = "Chai Point",
                    description = "With friends",
                    state = TxnState.UNVERIFIED,
                    source = TxnSource.SMS,
                    bankRef = "UTR123456",
                    sourceMessageId = "msg-9",
                    accountFragment = "4321",
                    transferGroupId = "group-1",
                    budgetIds = setOf(BudgetId("bud-b"), BudgetId("bud-a")),
                    goalId = GoalId("goal-1"),
                ),
                keysStoredIn = mapOf("budget_ids" to "budget_transaction"),
            ),
            // `tag_ids` has no column: a line's tags are rows of `transaction_line_tag`, a listed non-entity
            // table, and the audit trail records them as the sorted ids joined with `,` (IT §4).
            AuditedTable(
                "transaction_line",
                TransactionLine(
                    EntityMeta(TransactionLineId("line-1"), at, at, UserId("user-1"), DeviceId("device-1")),
                    transactionId = TransactionId("txn-1"),
                    position = 1,
                    amount = Paise(50_000),
                    categoryId = CategoryId("cat-1"),
                    note = "Snacks",
                    tagIds = setOf(TagId("tag-b"), TagId("tag-a")),
                ),
                keysStoredIn = mapOf("tag_ids" to "transaction_line_tag"),
            ),
            // `category_ids` and `tag_ids` have no column: a budget's scope is rows of `budget_category`
            // and `budget_tag`, listed non-entity tables, audited as the sorted ids joined with `,` (plan §4,
            // BD5). The sample is a CUSTOM AUTO SELECTED budget, so every optional column is set
            // (`custom_end_date`, `scope_kind` and both scope sets), and a column audited only when set
            // cannot hide.
            AuditedTable(
                "budget",
                Budget(
                    EntityMeta(BudgetId("bud-1"), at, at, UserId("user-1"), DeviceId("device-1")),
                    name = "Trip to Goa",
                    schedule =
                        BudgetSchedule(
                            PeriodType.CUSTOM,
                            LocalDate.of(2026, 11, 1),
                            LocalDate.of(2026, 12, 31),
                        ),
                    counting =
                        BudgetCounting.Auto(
                            BudgetScope(setOf(CategoryId("cat-b"), CategoryId("cat-a")), setOf(TagId("tag-a"))),
                        ),
                    alertThresholdBps = 8_000,
                ),
                keysStoredIn = mapOf("category_ids" to "budget_category", "tag_ids" to "budget_tag"),
            ),
            AuditedTable(
                "budget_revision",
                BudgetRevision(
                    EntityMeta(BudgetRevisionId("rev-1"), at, at, UserId("user-1"), DeviceId("device-1")),
                    budgetId = BudgetId("bud-1"),
                    effectiveFrom = LocalDate.of(2026, 11, 1),
                    limitAmount = Paise(800_00),
                ),
            ),
            // `tag_ids` has no column: a rule's tags are rows of `recurring_rule_tag`, a listed non-entity table,
            // audited as the sorted ids joined with `,` (slice E plan §4). The sample is a paused TRANSFER with
            // an end date, so `to_account_id`, `end_date` and `status_since` are set; `category_id` and
            // `max_count` cannot be (a transfer has no category, a rule has at most one end), and the check
            // compares the audited key set, which holds every key whether or not its value is null.
            AuditedTable(
                "recurring_rule",
                RecurringRule(
                    EntityMeta(RecurringRuleId("rule-1"), at, at, UserId("user-1"), DeviceId("device-1")),
                    name = "Monthly saving",
                    kind = RuleKind.RECURRING,
                    type = TransactionType.TRANSFER,
                    amount = Paise(500_000),
                    accountId = AccountId("acc-1"),
                    toAccountId = AccountId("acc-2"),
                    categoryId = null,
                    tagIds = setOf(TagId("tag-b"), TagId("tag-a")),
                    frequency = Frequency.MONTHLY,
                    repeatEvery = 1,
                    startDate = LocalDate.of(2026, 11, 1),
                    endDate = LocalDate.of(2027, 10, 31),
                    maxCount = null,
                    mode = RuleMode.CONFIRM,
                    status = RuleStatus.PAUSED,
                    statusSince = LocalDate.of(2026, 12, 1),
                ),
                keysStoredIn = mapOf("tag_ids" to "recurring_rule_tag"),
            ),
            // Every column of `recurring_occurrence` is audited, none allowlisted.
            AuditedTable(
                "recurring_occurrence",
                Occurrence(
                    EntityMeta(OccurrenceId("occ-1"), at, at, UserId("user-1"), DeviceId("device-1")),
                    ruleId = RecurringRuleId("rule-1"),
                    dueDate = LocalDate.of(2026, 11, 1),
                    state = OccurrenceState.CREATED,
                    transactionId = TransactionId("txn-1"),
                ),
            ),
            // Every column of `loan` is audited, none allowlisted. The sample sets every optional field (name,
            // fragment, tenure, principal, rate, closing day) so a column audited only when set cannot hide.
            AuditedTable(
                "loan",
                Loan(
                    EntityMeta(LoanId("loan-1"), at, at, UserId("user-1"), DeviceId("device-1")),
                    lender = "HDFC Bank",
                    name = "Home loan",
                    accountFragment = "4321",
                    emiAmount = Paise(4_512_300),
                    firstEmiDate = LocalDate.of(2019, 4, 5),
                    tenureMonths = 240,
                    emisBeforeTracking = 92,
                    principal = Paise(500_000_000),
                    interestRateBps = 850,
                    closedOn = LocalDate.of(2026, 12, 1),
                ),
            ),
            // Every column of `goal` is audited, none allowlisted. The sample sets the optional target date.
            AuditedTable(
                "goal",
                Goal(
                    EntityMeta(GoalId("goal-1"), at, at, UserId("user-1"), DeviceId("device-1")),
                    name = "Emergency fund",
                    targetAmount = Paise(10_000_000),
                    targetDate = LocalDate.of(2027, 3, 31),
                    savedBeforeTracking = Paise(4_000_000),
                ),
            ),
            AuditedTable("sample_thing", SampleThing(meta, "Chai", Paise(2_500), "hot")),
        )

    /**
     * Tables that are not audited entities, with the reason: `audit_entry` is the audit trail itself
     * (immutable, so nothing audits it); `room_master_table` is Room's own identity-hash row;
     * `android_metadata` and `sqlite_sequence` are SQLite's; `transaction_line_tag` is the join table of a
     * line's tags: it has no meta columns and no row of its own to audit, and its content is audited as the
     * line's `tag_ids` (see [AuditedTable.keysStoredIn]).
     *
     * The full-text indexes (slice C D6) are derived, unaudited tables: `transaction_fts` and
     * `transaction_line_fts` hold only a searchable copy of text that `ledger_transaction` and
     * `transaction_line` already store and audit, with no meta columns and no row of their own. FTS4 also
     * creates a shadow table per index for its segments: `_segments` (the index blocks), `_segdir` (their
     * directory), `_docsize` (document sizes) and `_stat` (statistics). They are listed one by one, with no
     * name pattern, so a table named like one cannot slip through unaccounted.
     *
     * The budget scope join tables (slice D D3) are the same shape as `transaction_line_tag`:
     * `budget_category` and `budget_tag` hold a budget's scope, audited as the budget's `category_ids` and
     * `tag_ids` (see [AuditedTable.keysStoredIn]); `budget_transaction` holds a transaction's manual budget
     * assignments, audited as the transaction's `budget_ids` (written by `RoomTransactionRepository` since D3b).
     * None has meta columns or a row of its own to audit.
     *
     * `recurring_rule_tag` (slice E E3) is the same shape: a rule's tags, audited as the rule's `tag_ids`.
     */
    val notEntityTables: Set<String> =
        setOf(
            "audit_entry",
            "room_master_table",
            "android_metadata",
            "sqlite_sequence",
            "transaction_line_tag",
            "budget_category",
            "budget_tag",
            "budget_transaction",
            "recurring_rule_tag",
            "transaction_fts",
            "transaction_fts_segments",
            "transaction_fts_segdir",
            "transaction_fts_docsize",
            "transaction_fts_stat",
            "transaction_line_fts",
            "transaction_line_fts_segments",
            "transaction_line_fts_segdir",
            "transaction_line_fts_docsize",
            "transaction_line_fts_stat",
        )

    /**
     * Room's eight full-text content-sync triggers (slice C D6): before update, before delete, after update and
     * after insert, on each of the two content tables. They sit in `sqlite_master` beside the audit triggers, so a
     * test that lists **every** trigger expects `AuditTriggers.TRIGGER_NAMES + ftsSyncTriggers`. The instrumented
     * tests keep their own copy (`FtsSyncTriggers`): `androidTest` cannot see this source set.
     */
    val ftsSyncTriggers: Set<String> =
        listOf("transaction_fts", "transaction_line_fts")
            .flatMap { index ->
                listOf("BEFORE_UPDATE", "BEFORE_DELETE", "AFTER_UPDATE", "AFTER_INSERT")
                    .map { "room_fts_content_sync_${index}_$it" }
            }.toSet()
}
