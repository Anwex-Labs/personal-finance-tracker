package dev.imagh.pft.recurring

import dev.imagh.pft.ledger.entity.EntityMeta
import dev.imagh.pft.ledger.entity.LedgerEntity
import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.ledger.ids.TagId
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.schedule.Frequency
import dev.imagh.pft.recurring.schedule.RecurrenceSchedule
import java.time.LocalDate

/**
 * A template and a schedule that generate transactions (plan ED4): "pay Rs 15,000 rent from HDFC on the 1st of
 * every month". Built only by [RecurringService], which validates what the user typed; a stored row is rebuilt
 * through this constructor, so the parts are checked here too and **construction fails closed** with
 * `IllegalArgumentException` (a fixed message, no content) when they disagree:
 * - a TRANSFER has a destination account and no category; any other type has no destination;
 * - a SUBSCRIPTION is an EXPENSE;
 * - a rule is an EMI exactly when it has a [loanId], and an EMI is an EXPENSE (slice F, plan FD9);
 * - [statusSince] is null for ACTIVE and set for PAUSED and CANCELLED;
 * and the schedule must be valid (`LedgerError.InvalidRange`, from [RecurrenceSchedule.validated]).
 *
 * **Why the fields are flat.** The audit check requires one property per audited column, named as the column
 * (`AuditFieldsCheck`), so the schedule is stored as its parts ([frequency], [repeatEvery], [startDate],
 * [endDate], [maxCount]) and offered as [schedule].
 *
 * The rule's [kind], [type], schedule frequency, [repeatEvery], [startDate] and [anchorDay] are fixed at
 * creation (plan §12 Q1; anchor day plan AN4); [RecurringRuleEdit] cannot change them. Its [name] becomes the
 * title of every transaction it creates.
 *
 * @param name what the user calls it (for a subscription, the provider), trimmed, 1 to 100 characters.
 *   Not unique: two "Rent" rules are legitimate.
 * @param kind recurring, subscription or EMI (a loan's instalment, managed from the loan).
 * @param type EXPENSE, INCOME or TRANSFER.
 * @param amount what each generated transaction is for, positive (checked by [RecurringService]).
 * @param accountId the account the money leaves (expense, transfer) or arrives in (income).
 * @param toAccountId the account a transfer's money arrives in; null otherwise.
 * @param categoryId the category of the one item a generated transaction has; null for a transfer, and may be
 *   null (uncategorised) otherwise.
 * @param tagIds the tags on that item, in no order.
 * @param frequency how often it repeats, in steps of [repeatEvery].
 * @param repeatEvery the step: every 1 to 99 [frequency]s.
 * @param startDate the first due date.
 * @param endDate the last day a date may fall on, or null; at most one of this and [maxCount] is set.
 * @param maxCount how many dates there are in all, or null.
 * @param mode AUTO or CONFIRM.
 * @param status ACTIVE, PAUSED or CANCELLED.
 * @param statusSince the date the rule was paused or cancelled; null while ACTIVE.
 * @param loanId the loan this rule is the EMI schedule of; set exactly when [kind] is [RuleKind.EMI] and fixed at
 *   creation. Audited as `loan_id`.
 * @param anchorDay the real day of the month when [startDate] was clamped to a short month's last day (28 Feb
 *   standing for the 31st, anchor 31), or null for the start's own day, which is every rule but a loan's EMI
 *   rule whose first EMI falls on the 29th to 31st. Only `EmiRuleWriter` sets it; the form never does. Audited
 *   as `anchor_day`. Its canonical form is checked with the schedule ([RecurrenceSchedule.anchorDay]), so an
 *   inconsistent one fails construction with `LedgerError.InvalidRange`.
 */
data class RecurringRule(
    override val meta: EntityMeta<RecurringRuleId>,
    val name: String,
    val kind: RuleKind,
    val type: TransactionType,
    val amount: Paise,
    val accountId: AccountId,
    val toAccountId: AccountId?,
    val categoryId: CategoryId?,
    val tagIds: Set<TagId>,
    val frequency: Frequency,
    val repeatEvery: Int,
    val startDate: LocalDate,
    val endDate: LocalDate?,
    val maxCount: Int?,
    val mode: RuleMode,
    val status: RuleStatus,
    val statusSince: LocalDate?,
    val loanId: LoanId? = null,
    val anchorDay: Int? = null,
) : LedgerEntity<RecurringRuleId, RecurringRule> {
    init {
        val isTransfer = type == TransactionType.TRANSFER
        require(!isTransfer || toAccountId != null) { "A recurring transfer needs a destination account" }
        require(isTransfer || toAccountId == null) { "Only a recurring transfer has a destination account" }
        require(!isTransfer || categoryId == null) { "A recurring transfer has no category" }
        require(kind != RuleKind.SUBSCRIPTION || type == TransactionType.EXPENSE) { "A subscription is an expense" }
        require((kind == RuleKind.EMI) == (loanId != null)) { "A rule is an EMI exactly when it has a loan" }
        require(kind != RuleKind.EMI || type == TransactionType.EXPENSE) { "An EMI is an expense" }
        require(status == RuleStatus.ACTIVE || statusSince != null) { "A paused or cancelled rule says since when" }
        require(status != RuleStatus.ACTIVE || statusSince == null) { "An active rule has no status date" }
        schedule.validated()
    }

    override val auditType = "recurring_rule"

    /** When it falls due (validated). */
    val schedule: RecurrenceSchedule
        get() = RecurrenceSchedule(frequency, repeatEvery, startDate, endDate, maxCount, anchorDay)

    /**
     * Every column under its name. Enums by name, dates as ISO text, the amount in paise, `tag_ids` the ids
     * sorted by their text and joined with `,` (null when there are none, as a line's), so the same set always
     * audits the same way.
     */
    override fun auditFields(): Map<String, String?> =
        mapOf(
            "name" to name,
            "kind" to kind.name,
            "type" to type.name,
            "amount" to amount.value.toString(),
            "account_id" to accountId.value,
            "to_account_id" to toAccountId?.value,
            "category_id" to categoryId?.value,
            "tag_ids" to
                tagIds
                    .map { it.value }
                    .sorted()
                    .joinToString(",")
                    .ifEmpty { null },
            "frequency" to frequency.name,
            "repeat_every" to repeatEvery.toString(),
            "start_date" to startDate.toString(),
            "end_date" to endDate?.toString(),
            "max_count" to maxCount?.toString(),
            "mode" to mode.name,
            "status" to status.name,
            "status_since" to statusSince?.toString(),
            "loan_id" to loanId?.value,
            "anchor_day" to anchorDay?.toString(),
        )

    override fun withMeta(meta: EntityMeta<RecurringRuleId>) = copy(meta = meta)
}
