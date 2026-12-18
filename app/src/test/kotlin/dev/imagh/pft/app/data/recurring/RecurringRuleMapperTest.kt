package dev.imagh.pft.app.data.recurring

import dev.imagh.pft.app.data.common.MetaColumns
import dev.imagh.pft.ledger.entity.EntityMeta
import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.ids.DeviceId
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.ledger.ids.TagId
import dev.imagh.pft.ledger.ids.UserId
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.RecurringRule
import dev.imagh.pft.recurring.RuleKind
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.RuleStatus
import dev.imagh.pft.recurring.schedule.Frequency
import dev.imagh.pft.recurring.schedule.OccurrenceEngine
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.withClue
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

/**
 * [RecurringRuleMapper]: the stored shape of a rule and its fail-closed reads (slice E plan §4, ED4). A stored
 * rule is untrusted on read (a corrupt row, or data synced from a newer version in M2), and every stored value
 * here drives generation (the schedule, the template, the mode), so an inconsistent one **fails closed** with
 * `IllegalStateException`, never a fallback. Each message names the **column** and never the stored value
 * (CLAUDE.md §3.7): the hostile values below carry [SECRET], which no message may contain. Each guard has its own
 * test, built so that no other check would refuse the same row (a guard removed makes its test fail).
 */
class RecurringRuleMapperTest {
    private val at = Instant.parse("2026-12-01T10:00:00.123Z")
    private val millis = at.toEpochMilli()
    private val meta = EntityMeta(RecurringRuleId("rule-1"), at, at, UserId("user-1"), DeviceId("device-1"))

    private fun row(
        kind: String = "RECURRING",
        type: String = "EXPENSE",
        amount: Long = 1_500_000,
        toAccountId: String? = null,
        categoryId: String? = "cat-1",
        frequency: String = "MONTHLY",
        repeatEvery: Int = 1,
        startDate: String = "2026-12-01",
        endDate: String? = null,
        maxCount: Int? = null,
        mode: String = "AUTO",
        status: String = "ACTIVE",
        statusSince: String? = null,
        loanId: String? = null,
        anchorDay: Int? = null,
    ) = RecurringRuleEntity(
        meta = MetaColumns("rule-1", millis, millis, "user-1", "device-1", null, null),
        name = "Rent",
        kind = kind,
        type = type,
        amount = amount,
        accountId = "acc-1",
        toAccountId = toAccountId,
        categoryId = categoryId,
        frequency = frequency,
        repeatEvery = repeatEvery,
        startDate = startDate,
        endDate = endDate,
        maxCount = maxCount,
        mode = mode,
        status = status,
        statusSince = statusSince,
        loanId = loanId,
        anchorDay = anchorDay,
    )

    private fun rule(
        kind: RuleKind = RuleKind.RECURRING,
        type: TransactionType = TransactionType.EXPENSE,
        toAccountId: AccountId? = null,
        categoryId: CategoryId? = CategoryId("cat-1"),
        tagIds: Set<TagId> = emptySet(),
        frequency: Frequency = Frequency.MONTHLY,
        endDate: LocalDate? = null,
        maxCount: Int? = null,
        mode: RuleMode = RuleMode.AUTO,
        status: RuleStatus = RuleStatus.ACTIVE,
        statusSince: LocalDate? = null,
        loanId: LoanId? = null,
        startDate: LocalDate = LocalDate.of(2026, 12, 1),
        anchorDay: Int? = null,
    ) = RecurringRule(
        meta = meta,
        name = "Rent",
        kind = kind,
        type = type,
        amount = Paise(1_500_000),
        accountId = AccountId("acc-1"),
        toAccountId = toAccountId,
        categoryId = categoryId,
        tagIds = tagIds,
        frequency = frequency,
        repeatEvery = 1,
        startDate = startDate,
        endDate = endDate,
        maxCount = maxCount,
        mode = mode,
        status = status,
        statusSince = statusSince,
        loanId = loanId,
        anchorDay = anchorDay,
    )

    /** Reads [row] and returns the message of the `IllegalStateException` it must raise. */
    private fun refusal(
        row: RecurringRuleEntity,
        tagIds: Set<TagId> = emptySet(),
    ): String = shouldThrow<IllegalStateException> { RecurringRuleMapper.toModel(row, tagIds) }.message.orEmpty()

    // Round trips ----------------------------------------------------------------------------------

    @Test
    fun `every shape of rule round-trips through its row and its tag ids`() {
        val shapes =
            listOf(
                rule(),
                rule(type = TransactionType.INCOME, categoryId = null, tagIds = setOf(TagId("t1"), TagId("t2"))),
                rule(kind = RuleKind.SUBSCRIPTION, frequency = Frequency.YEARLY, maxCount = 3, mode = RuleMode.CONFIRM),
                rule(
                    type = TransactionType.TRANSFER,
                    toAccountId = AccountId("acc-2"),
                    categoryId = null,
                    frequency = Frequency.WEEKLY,
                    endDate = LocalDate.of(2027, 6, 30),
                    status = RuleStatus.PAUSED,
                    statusSince = LocalDate.of(2026, 12, 5),
                ),
                rule(kind = RuleKind.EMI, loanId = LoanId("loan-1")),
                rule(
                    frequency = Frequency.DAILY,
                    status = RuleStatus.CANCELLED,
                    statusSince = LocalDate.of(2026, 12, 5),
                ),
            )

        shapes.forEach { model ->
            RecurringRuleMapper.toModel(RecurringRuleMapper.toRow(model), model.tagIds) shouldBe model
        }
    }

    @Test
    fun `the row holds enums by name, dates as ISO text and the amount as paise`() {
        val stored =
            RecurringRuleMapper.toRow(
                rule(
                    kind = RuleKind.SUBSCRIPTION,
                    frequency = Frequency.YEARLY,
                    endDate = LocalDate.of(2030, 1, 31),
                    mode = RuleMode.CONFIRM,
                    status = RuleStatus.PAUSED,
                    statusSince = LocalDate.of(2026, 12, 5),
                ),
            )

        stored.kind shouldBe "SUBSCRIPTION"
        stored.type shouldBe "EXPENSE"
        stored.frequency shouldBe "YEARLY"
        stored.mode shouldBe "CONFIRM"
        stored.status shouldBe "PAUSED"
        stored.amount shouldBe 1_500_000L
        stored.repeatEvery shouldBe 1
        stored.startDate shouldBe "2026-12-01"
        stored.endDate shouldBe "2030-01-31"
        stored.maxCount shouldBe null
        stored.statusSince shouldBe "2026-12-05"
        stored.accountId shouldBe "acc-1"
        stored.categoryId shouldBe "cat-1"
        stored.toAccountId shouldBe null
        stored.meta.id shouldBe "rule-1"
        stored.meta.createdAt shouldBe millis
    }

    // Unknown enum names and unparsable dates --------------------------------------------------------

    @Test
    fun `an unknown kind, type, frequency, mode or status fails closed naming the column and not the value`() {
        val cases =
            mapOf(
                "kind" to row(kind = SECRET),
                "type" to row(type = SECRET),
                "frequency" to row(frequency = SECRET),
                "mode" to row(mode = SECRET),
                "status" to row(status = SECRET),
            )

        cases.forEach { (column, stored) ->
            val message = refusal(stored)
            message shouldContain "column $column"
            message shouldNotContain SECRET
        }
    }

    @Test
    fun `an enum name in the wrong case is unknown, not folded`() {
        refusal(row(frequency = "monthly")) shouldContain "column frequency"
    }

    @Test
    fun `an unparsable start date, end date or status date fails closed naming the column and not the value`() {
        val cases =
            mapOf(
                "start_date" to row(startDate = SECRET),
                "end_date" to row(endDate = SECRET),
                "status_since" to row(status = "PAUSED", statusSince = SECRET),
            )

        cases.forEach { (column, stored) ->
            val message = refusal(stored)
            message shouldContain "column $column"
            message shouldNotContain SECRET
        }
    }

    @Test
    fun `a date that is not ISO text is unparsable`() {
        refusal(row(startDate = "01/12/2026")) shouldContain "column start_date"
        refusal(row(startDate = "2026-02-30")) shouldContain "column start_date"
    }

    // Numbers ----------------------------------------------------------------------------------------

    @Test
    fun `a zero or negative amount fails closed naming the column and not the value`() {
        listOf(0L, -1L, -987_654_321L).forEach { stored ->
            val message = refusal(row(amount = stored))
            message shouldContain "column amount"
            message shouldNotContain "987654321"
        }
    }

    @Test
    fun `a zero or negative repeat_every fails closed naming the column and not the value`() {
        listOf(0, -1, -7654).forEach { stored ->
            val message = refusal(row(repeatEvery = stored))
            message shouldContain "column repeat_every"
            message shouldNotContain "7654"
        }
    }

    @Test
    fun `an end date and a count together fail closed naming both columns`() {
        val message = refusal(row(endDate = "2027-12-01", maxCount = 12))

        message shouldContain "column end_date"
        message shouldContain "column max_count"
    }

    @Test
    fun `a schedule outside the limits fails closed without naming a value`() {
        val cases =
            listOf(
                row(repeatEvery = 100),
                row(endDate = "2026-11-30"),
                row(maxCount = 0),
                row(maxCount = 1_201),
                row(startDate = "0000-01-01"),
            )

        cases.forEach { stored ->
            val message = refusal(stored)
            message shouldContain "schedule"
            message shouldNotContain "2026"
        }
    }

    // The ED4 init disagreements ----------------------------------------------------------------------

    @Test
    fun `a transfer without a destination account fails closed naming the column`() {
        refusal(row(type = "TRANSFER", toAccountId = null, categoryId = null)) shouldContain "column to_account_id"
    }

    @Test
    fun `a destination account on a row that is not a transfer fails closed naming the column and not the value`() {
        val message = refusal(row(type = "EXPENSE", toAccountId = SECRET))

        message shouldContain "column to_account_id"
        message shouldNotContain SECRET
    }

    @Test
    fun `a transfer with a category fails closed naming the column and not the value`() {
        val message = refusal(row(type = "TRANSFER", toAccountId = "acc-2", categoryId = SECRET))

        message shouldContain "column category_id"
        message shouldNotContain SECRET
    }

    @Test
    fun `a subscription that is not an expense fails closed naming the columns`() {
        val income = refusal(row(kind = "SUBSCRIPTION", type = "INCOME"))
        val transfer = refusal(row(kind = "SUBSCRIPTION", type = "TRANSFER", toAccountId = "acc-2", categoryId = null))

        listOf(income, transfer).forEach { message ->
            message shouldContain "column kind"
            message shouldContain "column type"
        }
    }

    @Test
    fun `an active rule carrying a status date fails closed naming the column and not the value`() {
        val message = refusal(row(status = "ACTIVE", statusSince = "2026-12-05"))

        message shouldContain "column status_since"
        message shouldNotContain "2026-12-05"
    }

    @Test
    fun `a paused or cancelled rule without a status date fails closed naming the column`() {
        refusal(row(status = "PAUSED", statusSince = null)) shouldContain "column status_since"
        refusal(row(status = "CANCELLED", statusSince = null)) shouldContain "column status_since"
    }

    // The loan link (slice F, FD9) ---------------------------------------------------------------------

    @Test
    fun `an EMI rule stores its loan id and a rule that is not an EMI stores none`() {
        RecurringRuleMapper.toRow(rule(kind = RuleKind.EMI, loanId = LoanId("loan-1"))).let {
            it.kind shouldBe "EMI"
            it.loanId shouldBe "loan-1"
        }
        RecurringRuleMapper.toRow(rule()).loanId shouldBe null
    }

    @Test
    fun `an EMI row without a loan id fails closed naming the column`() {
        refusal(row(kind = "EMI", loanId = null)) shouldContain "column loan_id"
    }

    @Test
    fun `a loan id on a row that is not an EMI fails closed naming the column and not the value`() {
        for (kind in listOf("RECURRING", "SUBSCRIPTION")) {
            val message = refusal(row(kind = kind, loanId = SECRET))

            message shouldContain "column loan_id"
            message shouldNotContain SECRET
        }
    }

    @Test
    fun `an EMI that is not an expense fails closed naming the columns`() {
        val income = refusal(row(kind = "EMI", type = "INCOME", loanId = "loan-1"))
        val transfer =
            refusal(row(kind = "EMI", type = "TRANSFER", toAccountId = "acc-2", categoryId = null, loanId = "loan-1"))

        listOf(income, transfer).forEach { message ->
            message shouldContain "column kind"
            message shouldContain "column type"
        }
    }

    // The anchor day (anchor day plan AN8) --------------------------------------------------------------

    @Test
    fun `an anchored EMI rule round-trips its anchor day, and a rule without one stores null`() {
        val anchored =
            rule(kind = RuleKind.EMI, loanId = LoanId("loan-1"), startDate = LocalDate.of(2026, 2, 28), anchorDay = 31)

        val stored = RecurringRuleMapper.toRow(anchored)

        stored.anchorDay shouldBe 31
        RecurringRuleMapper.toModel(stored, emptySet()) shouldBe anchored
        RecurringRuleMapper.toRow(rule()).anchorDay shouldBe null
        RecurringRuleMapper.toModel(RecurringRuleMapper.toRow(rule()), emptySet()).anchorDay shouldBe null
    }

    @Test
    fun `a stored anchor day reaches the schedule, so the due dates are the loan's real days`() {
        val model =
            RecurringRuleMapper.toModel(
                row(kind = "EMI", loanId = "loan-1", startDate = "2026-02-28", anchorDay = 31),
                emptySet(),
            )

        model.schedule.anchorDay shouldBe 31
        OccurrenceEngine.dueDates(model.schedule, LocalDate.of(2026, 3, 1), LocalDate.of(2026, 4, 30)) shouldBe
            listOf(LocalDate.of(2026, 3, 31), LocalDate.of(2026, 4, 30))
    }

    @Test
    fun `an inconsistent anchor day fails closed naming the column and not the value`() {
        val cases =
            mapOf(
                "on a daily rule" to row(frequency = "DAILY", startDate = "2026-02-28", anchorDay = 31),
                "past the 31st" to row(startDate = "2026-02-28", anchorDay = 32),
                "equal to the start's day" to row(startDate = "2026-01-31", anchorDay = 31),
                "below the start's day" to row(startDate = "2026-01-31", anchorDay = 30),
                "on a start that is not a month's last day" to row(startDate = "2026-02-27", anchorDay = 31),
            )

        cases.forEach { (case, stored) ->
            val message = refusal(stored)
            withClue(case) {
                message shouldContain "column anchor_day"
                message shouldNotContain "31"
                message shouldNotContain "32"
            }
        }
    }

    @Test
    fun `a schedule outside the limits keeps its own message whether or not the row has an anchor day`() {
        val plain = refusal(row(repeatEvery = 100))
        val anchored = refusal(row(repeatEvery = 100, startDate = "2026-02-28", anchorDay = 31))

        plain shouldContain "schedule columns are outside the allowed limits"
        anchored shouldBe plain
    }

    private companion object {
        /** A value no message may repeat. */
        const val SECRET = "SECRET-7731"
    }
}
