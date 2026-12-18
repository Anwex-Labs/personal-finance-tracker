package dev.imagh.pft.app.data.recurring

import dev.imagh.pft.app.data.common.MetaMapper
import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.ledger.ids.TagId
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.RecurringRule
import dev.imagh.pft.recurring.RuleKind
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.RuleStatus
import dev.imagh.pft.recurring.schedule.Frequency
import dev.imagh.pft.recurring.schedule.RecurrenceSchedule
import java.time.LocalDate
import java.time.format.DateTimeParseException

/**
 * Maps a core [RecurringRule] to its [RecurringRuleEntity] row and back. The tag ids live in a join table, so
 * [toModel] takes the ids the repository read from it (as `BudgetMapper` takes a scope's).
 *
 * A stored rule is untrusted on read (a corrupt row, or data synced from a newer version in M2), and every
 * stored value here **drives generation** rather than looks (the schedule, the template, the mode), so an
 * inconsistent one **fails closed** with `IllegalStateException`, never a fallback (plan §4, data-model.md).
 * Each message names the **column** and never the stored value (CLAUDE.md §3.7). The checks are explicit and
 * independent, so no one check hides another, and they run before [RecurringRule] is built: its own `init`
 * would refuse the same disagreements, but with a different exception type and no column named.
 *
 * What the mapper checks (plan §4): an unknown `kind`/`type`/`frequency`/`mode`/`status`, an unparsable date, a
 * non-positive `amount` or `repeat_every`, both `end_date` and `max_count`, a transfer without `to_account_id` or
 * with a `category_id`, a `to_account_id` on anything else, a subscription or EMI that is not an expense, an EMI
 * without `loan_id` (or a `loan_id` on any other kind), and `status_since` set for an ACTIVE rule or missing for a
 * PAUSED or CANCELLED one. The schedule is then checked in two stages (anchor day plan AN8): without its anchor
 * first, so a schedule that passes all of the above but is still outside the limits (a step over 99, an end
 * before the start, a count over 1,200) is reported without naming a column or a value; then with `anchor_day`,
 * where an anchor that is not canonical (set on a daily or weekly rule, over 31, not later than the start's day,
 * or on a start that is not a month's last day) fails naming `anchor_day`.
 */
object RecurringRuleMapper {
    /** The rule row for [model]; the tag ids are written to the join table by [RoomRecurringRuleRepository]. */
    fun toRow(model: RecurringRule): RecurringRuleEntity =
        RecurringRuleEntity(
            meta = MetaMapper.toColumns(model.meta),
            name = model.name,
            kind = model.kind.name,
            type = model.type.name,
            amount = model.amount.value,
            accountId = model.accountId.value,
            toAccountId = model.toAccountId?.value,
            categoryId = model.categoryId?.value,
            frequency = model.frequency.name,
            repeatEvery = model.repeatEvery,
            startDate = model.startDate.toString(),
            endDate = model.endDate?.toString(),
            maxCount = model.maxCount,
            mode = model.mode.name,
            status = model.status.name,
            statusSince = model.statusSince?.toString(),
            loanId = model.loanId?.value,
            anchorDay = model.anchorDay,
        )

    /**
     * The rule stored in [row] with the [tagIds] read from the join table.
     *
     * @throws IllegalStateException if any stored value is one this build cannot read or the parts disagree
     *   (the message names the column, never the value).
     */
    fun toModel(
        row: RecurringRuleEntity,
        tagIds: Set<TagId>,
    ): RecurringRule {
        val kind = parseEnum(RuleKind.entries, row.kind, "kind")
        val type = parseEnum(TransactionType.entries, row.type, "type")
        val frequency = parseEnum(Frequency.entries, row.frequency, "frequency")
        val mode = parseEnum(RuleMode.entries, row.mode, "mode")
        val status = parseEnum(RuleStatus.entries, row.status, "status")
        val startDate = parseDate(row.startDate, "start_date")
        val endDate = row.endDate?.let { parseDate(it, "end_date") }
        val statusSince = row.statusSince?.let { parseDate(it, "status_since") }
        check(row.amount > 0) { "A recurring rule row has a non-positive value in column amount" }
        check(row.repeatEvery > 0) { "A recurring rule row has a non-positive value in column repeat_every" }
        check(endDate == null || row.maxCount == null) {
            "A recurring rule row has both column end_date and column max_count set"
        }
        requireTemplateConsistent(kind, type, row)
        requireStatusConsistent(status, statusSince)
        requireAnchorConsistent(RecurrenceSchedule(frequency, row.repeatEvery, startDate, endDate, row.maxCount), row)
        return RecurringRule(
            meta = MetaMapper.toMeta(row.meta, ::RecurringRuleId),
            name = row.name,
            kind = kind,
            type = type,
            amount = Paise(row.amount),
            accountId = AccountId(row.accountId),
            toAccountId = row.toAccountId?.let(::AccountId),
            categoryId = row.categoryId?.let(::CategoryId),
            tagIds = tagIds,
            frequency = frequency,
            repeatEvery = row.repeatEvery,
            startDate = startDate,
            endDate = endDate,
            maxCount = row.maxCount,
            mode = mode,
            status = status,
            statusSince = statusSince,
            loanId = row.loanId?.let(::LoanId),
            anchorDay = row.anchorDay,
        )
    }

    /**
     * The destination account, the category and the kind must tell the type's story (plan ED4): a transfer has a
     * destination and no category, any other type has no destination, a subscription and an EMI are expenses, and a
     * rule has a loan exactly when it is an EMI (FD9). Each is its own check so a mutation of any one rule fails on
     * its own.
     */
    private fun requireTemplateConsistent(
        kind: RuleKind,
        type: TransactionType,
        row: RecurringRuleEntity,
    ) {
        if (type == TransactionType.TRANSFER) {
            check(row.toAccountId != null) { "A recurring rule row is missing column to_account_id" }
            check(row.categoryId == null) { "A recurring rule row has an unexpected value in column category_id" }
        } else {
            check(row.toAccountId == null) { "A recurring rule row has an unexpected value in column to_account_id" }
        }
        check(kind != RuleKind.SUBSCRIPTION || type == TransactionType.EXPENSE) {
            "A recurring rule row's column kind disagrees with its column type"
        }
        check(kind != RuleKind.EMI || type == TransactionType.EXPENSE) {
            "A recurring rule row's column kind disagrees with its column type"
        }
        check(kind != RuleKind.EMI || row.loanId != null) { "A recurring rule row is missing column loan_id" }
        check(kind == RuleKind.EMI || row.loanId == null) {
            "A recurring rule row has an unexpected value in column loan_id"
        }
    }

    /** `status_since` is set exactly when the rule is paused or cancelled. */
    private fun requireStatusConsistent(
        status: RuleStatus,
        statusSince: LocalDate?,
    ) {
        if (status == RuleStatus.ACTIVE) {
            check(statusSince == null) { "A recurring rule row has an unexpected value in column status_since" }
        } else {
            check(statusSince != null) { "A recurring rule row is missing column status_since" }
        }
    }

    /**
     * The schedule in two stages (anchor day plan AN8), so a bad anchor is never blamed on the rest. First the
     * schedule **without** its anchor must be in limits ([requireScheduleInLimits]). Then, with `anchor_day`,
     * an anchor that is not canonical (on a frequency that is not monthly or yearly, past the 31st, not later than
     * the start's day, or on a start that is not a month's last day) fails naming `anchor_day`, never its value.
     */
    private fun requireAnchorConsistent(
        schedule: RecurrenceSchedule,
        row: RecurringRuleEntity,
    ) {
        requireScheduleInLimits(schedule)
        try {
            schedule.copy(anchorDay = row.anchorDay).validated()
        } catch (_: LedgerError.InvalidRange) {
            error("A recurring rule row has an unexpected value in column anchor_day")
        }
    }

    /** The schedule's own limits (step, count and years), which the explicit checks above do not cover. */
    private fun requireScheduleInLimits(schedule: RecurrenceSchedule) {
        try {
            schedule.validated()
        } catch (_: LedgerError.InvalidRange) {
            error("A recurring rule row's schedule columns are outside the allowed limits")
        }
    }

    private fun <T : Enum<T>> parseEnum(
        values: List<T>,
        stored: String,
        column: String,
    ): T =
        checkNotNull(values.firstOrNull { it.name == stored }) {
            "A recurring rule row has an unknown value in column $column"
        }

    private fun parseDate(
        stored: String,
        column: String,
    ): LocalDate =
        try {
            LocalDate.parse(stored)
        } catch (_: DateTimeParseException) {
            error("A recurring rule row has an unparsable date in column $column")
        }
}
