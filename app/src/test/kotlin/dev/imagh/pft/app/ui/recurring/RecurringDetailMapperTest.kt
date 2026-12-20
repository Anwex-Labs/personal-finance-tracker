package dev.imagh.pft.app.ui.recurring

import dev.imagh.pft.app.ui.common.MoneySemantic
import dev.imagh.pft.app.ui.common.MoneyTone
import dev.imagh.pft.app.ui.common.RowAmount
import dev.imagh.pft.app.ui.common.RowBadge
import dev.imagh.pft.app.ui.recurring.RecurringFixtures.rule
import dev.imagh.pft.app.ui.recurring.RecurringFixtures.today
import dev.imagh.pft.ledger.entity.EntityMeta
import dev.imagh.pft.ledger.ids.DeviceId
import dev.imagh.pft.ledger.ids.OccurrenceId
import dev.imagh.pft.ledger.ids.TagId
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.ledger.ids.UserId
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.Occurrence
import dev.imagh.pft.recurring.OccurrenceState
import dev.imagh.pft.recurring.ProblemState
import dev.imagh.pft.recurring.RecurringRule
import dev.imagh.pft.recurring.RuleDetail
import dev.imagh.pft.recurring.RuleKind
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.RuleStatus
import dev.imagh.pft.recurring.TemplateProblem
import dev.imagh.pft.recurring.TemplateRecord
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/**
 * [RecurringDetailMapper] (slice E E4d, plan ED18): the subtitle, chips, hero, "Needs attention" line, facts and
 * Dates rows of a rule's detail. Pure over hand-built reads, with plain English stand-ins for the string resources
 * (the real wording is pinned by `RecurringDetailTextsTest`). The stand-in for "every" does not pluralise: it prints
 * the frequency and the count it was given, so these tests prove the mapper passes the rule's own schedule through.
 */
class RecurringDetailMapperTest {
    private val texts =
        RecurringTexts(
            schedule =
                ScheduleWords(
                    every = { frequency, count -> "Every $count $frequency" },
                    date = { date, now ->
                        val day = "${date.dayOfMonth} ${date.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)}"
                        if (date.year == now.year) day else "$day ${date.year}"
                    },
                    due = { "Due $it" },
                    next = { "next $it" },
                    noMoreDates = "no more dates",
                    mode = { if (it == RuleMode.AUTO) "adds automatically" else "asks you" },
                ),
            status =
                StatusWords(
                    overdue = "Overdue",
                    today = "Today",
                    kind = RecurringFixtures::kindBadge,
                    pausedSince = { "Paused since $it" },
                    cancelled = "Cancelled",
                    couldntAdd = "Couldn't add automatically",
                ),
            sheet =
                SheetWords(
                    couldntAddBecause = { "Couldn't add automatically: $it" },
                    record = { it.name.lowercase() },
                    state = { it.name.lowercase() },
                ),
            activeCount = { "$it active" },
        )

    private val words =
        RecurringDetailWords(
            status =
                DetailStatusWords(
                    active = "Active",
                    paused = "Paused",
                    cancelled = "Cancelled",
                    stoppedSince = { "Stopped since $it" },
                ),
            labels =
                FactLabels(
                    schedule =
                        ScheduleLabels(
                            repeats = "Repeats",
                            firstDue = "First due",
                            ends = "Ends",
                            whenDue = "When due",
                        ),
                    accounts = AccountLabels(account = "Account", from = "From account", to = "To account"),
                    category = "Category",
                    tags = "Tags",
                ),
            values =
                FactValues(
                    never = "Never",
                    endsOn = { "On $it" },
                    endsAfter = { "After $it times" },
                    mode = { if (it == RuleMode.AUTO) "Add automatically" else "Ask me first" },
                    uncategorised = "Uncategorised",
                    unknown = "Unknown",
                ),
            dates =
                DateWords(
                    nextDue = { "Next due $it" },
                    row = { date, status -> "$date · $status" },
                    added = "Added",
                    addedThenDeleted = "Added, then deleted",
                    skipped = "Skipped",
                    waiting = "Waiting",
                ),
            attention =
                AttentionWords(
                    needsAttention = { "Needs attention: $it" },
                    item = { record, state -> "$record $state" },
                    record = {
                        when (it) {
                            TemplateRecord.ACCOUNT -> "account"
                            TemplateRecord.DESTINATION -> "destination account"
                            TemplateRecord.CATEGORY -> "category"
                            TemplateRecord.TAG -> "tag"
                        }
                    },
                    state = { it.name.lowercase() },
                ),
        )

    private val names = RuleNames(account = "HDFC", toAccount = "Savings", category = "Rent", tags = listOf("Home"))

    private fun read(
        rule: RecurringRule = rule(),
        nextDue: LocalDate? = LocalDate.of(2027, 1, 1),
        recent: List<Occurrence> = emptyList(),
        problems: Set<TemplateProblem> = emptySet(),
        live: Set<TransactionId> = emptySet(),
        names: RuleNames = this.names,
    ) = RecurringDetailRead(RuleDetail(rule, nextDue, recent, problems), names, live)

    private fun model(read: RecurringDetailRead = read()) = RecurringDetailMapper.model(read, today, texts, words)

    private fun occurrence(
        date: String,
        state: OccurrenceState,
        transaction: String? = null,
    ): Occurrence {
        val at = Instant.parse("2026-11-01T00:00:00Z")
        return Occurrence(
            EntityMeta(OccurrenceId("o-$date"), at, at, UserId("u"), DeviceId("d")),
            rule().meta.id,
            LocalDate.parse(date),
            state,
            transaction?.let { TransactionId(it) },
        )
    }

    private fun problem(
        record: TemplateRecord,
        state: ProblemState,
        id: String = "x",
    ) = TemplateProblem(record, id, state)

    // --- the header

    @Test
    fun `an active rule says its schedule and its next date, with the rule's name as the title`() {
        val model = model(read(rule(name = "Rent", every = 2)))

        model.title shouldBe "Rent"
        model.subtitle shouldBe "Every 2 MONTHLY · next 1 Jan 2027"
    }

    @Test
    fun `an active rule past its last date says there are no more dates`() {
        model(read(nextDue = null)).subtitle shouldBe "Every 1 MONTHLY · no more dates"
    }

    @Test
    fun `a paused rule says since when, and a cancelled one says since when it stopped`() {
        val paused = rule(status = RuleStatus.PAUSED, since = LocalDate.of(2026, 11, 3))
        val cancelled = rule(status = RuleStatus.CANCELLED, since = LocalDate.of(2026, 11, 3))

        model(read(paused, nextDue = null)).subtitle shouldBe "Paused since 3 Nov"
        model(read(cancelled, nextDue = null)).subtitle shouldBe "Stopped since 3 Nov"
    }

    @Test
    fun `an EMI rule has an EMI chip before its status`() {
        val neutral = { label: String -> RowBadge(label, MoneyTone.Neutral) }

        model(read(rule(kind = RuleKind.EMI))).chips shouldBe listOf(neutral("EMI"), neutral("Active"))
    }

    @Test
    fun `the status is a chip in words, with Subscription first for a subscription`() {
        val neutral = { label: String -> RowBadge(label, MoneyTone.Neutral) }

        model(read(rule())).chips shouldBe listOf(neutral("Active"))
        model(read(rule(status = RuleStatus.PAUSED, since = today), nextDue = null)).chips shouldBe
            listOf(neutral("Paused"))
        model(read(rule(status = RuleStatus.CANCELLED, since = today), nextDue = null)).chips shouldBe
            listOf(neutral("Cancelled"))
        model(read(rule(kind = RuleKind.SUBSCRIPTION))).chips shouldBe
            listOf(neutral("Subscription"), neutral("Active"))
    }

    @Test
    fun `the hero is the rule's amount as a magnitude with the meaning of its type`() {
        model(read(rule(rupees = 649))).amount shouldBe RowAmount(Paise(64_900), MoneySemantic.Expense)
        model(read(rule(type = TransactionType.INCOME, rupees = 50_000))).amount shouldBe
            RowAmount(Paise(5_000_000), MoneySemantic.Income)
        model(read(rule(type = TransactionType.TRANSFER, rupees = 1_000))).amount shouldBe
            RowAmount(Paise(100_000), MoneySemantic.Transfer)
    }

    // --- needs attention

    @Test
    fun `a rule whose references are all usable has no needs-attention line`() {
        model(read(problems = emptySet())).attention shouldBe null
    }

    @Test
    fun `an archived account reads Needs attention account archived`() {
        model(read(problems = setOf(problem(TemplateRecord.ACCOUNT, ProblemState.ARCHIVED)))).attention shouldBe
            "Needs attention: account archived"
    }

    @Test
    fun `every problem is said once, in a fixed order whatever order they arrive in`() {
        val problems =
            linkedSetOf(
                problem(TemplateRecord.TAG, ProblemState.DELETED, "t1"),
                problem(TemplateRecord.TAG, ProblemState.DELETED, "t2"),
                problem(TemplateRecord.CATEGORY, ProblemState.MISSING),
                problem(TemplateRecord.TAG, ProblemState.ARCHIVED, "t3"),
                problem(TemplateRecord.DESTINATION, ProblemState.DELETED),
                problem(TemplateRecord.ACCOUNT, ProblemState.ARCHIVED),
            )

        model(read(problems = problems)).attention shouldBe
            "Needs attention: account archived; destination account deleted; category missing; " +
            "tag archived; tag deleted"
    }

    // --- the facts

    @Test
    fun `an expense shows repeats, first due, ends, when due, account, category and tags`() {
        val expense = rule(mode = RuleMode.AUTO, every = 3).copy(tagIds = setOf(TagId("t1")))

        model(read(expense)).facts shouldBe
            listOf(
                RecurringDetailFact("Repeats", "Every 3 MONTHLY"),
                RecurringDetailFact("First due", "1 Nov"),
                RecurringDetailFact("Ends", "Never"),
                RecurringDetailFact("When due", "Add automatically"),
                RecurringDetailFact("Account", "HDFC"),
                RecurringDetailFact("Category", "Rent"),
                RecurringDetailFact("Tags", "Home"),
            )
    }

    @Test
    fun `a subscription shows the same facts as an expense`() {
        val subscription = rule(kind = RuleKind.SUBSCRIPTION)

        model(read(subscription)).facts.map { it.label } shouldBe
            listOf("Repeats", "First due", "Ends", "When due", "Account", "Category")
    }

    @Test
    fun `income shows an account and a category`() {
        model(read(rule(type = TransactionType.INCOME)))
            .facts
            .map { it.label to it.value }
            .takeLast(2) shouldBe listOf("Account" to "HDFC", "Category" to "Rent")
    }

    @Test
    fun `a transfer shows from and to accounts and no category`() {
        val transfer = rule(type = TransactionType.TRANSFER)

        model(read(transfer)).facts.map { it.label to it.value }.takeLast(2) shouldBe
            listOf("From account" to "HDFC", "To account" to "Savings")
        model(read(transfer)).facts.none { it.label == "Category" } shouldBe true
    }

    @Test
    fun `a rule with no tags has no tags fact and one with no category says uncategorised`() {
        val plain = rule(categoryId = null)

        model(read(plain, names = names.copy(category = null))).facts.last() shouldBe
            RecurringDetailFact("Category", "Uncategorised")
        model(read(plain)).facts.none { it.label == "Tags" } shouldBe true
    }

    @Test
    fun `a reference with no record is Unknown, never blank and never an id`() {
        val tagged = rule().copy(tagIds = setOf(TagId("t-gone")))
        val nameless = RuleNames()

        val facts = model(read(tagged, names = nameless)).facts

        facts.single { it.label == "Account" }.value shouldBe "Unknown"
        facts.single { it.label == "Category" }.value shouldBe "Unknown"
        facts.single { it.label == "Tags" }.value shouldBe "Unknown"
    }

    @Test
    fun `an end date and an end count are said in words`() {
        val onDate = rule().copy(endDate = LocalDate.of(2027, 3, 5))
        val afterCount = rule().copy(maxCount = 12)

        model(read(onDate)).facts.single { it.label == "Ends" }.value shouldBe "On 5 Mar 2027"
        model(read(afterCount)).facts.single { it.label == "Ends" }.value shouldBe "After 12 times"
    }

    @Test
    fun `several tags are listed in the order read gives them`() {
        val tagged = rule().copy(tagIds = setOf(TagId("t1"), TagId("t2")))

        model(read(tagged, names = names.copy(tags = listOf("Home", "Work")))).facts.last() shouldBe
            RecurringDetailFact("Tags", "Home, Work")
    }

    // --- the dates

    @Test
    fun `the next date is offered with its words, and none when there is none`() {
        model(read(nextDue = LocalDate.of(2027, 1, 1))).next shouldBe
            NextDate(LocalDate.of(2027, 1, 1), "Next due 1 Jan 2027")
        model(read(nextDue = null)).next shouldBe null
    }

    @Test
    fun `an added date opens its transaction`() {
        val recent = listOf(occurrence("2026-12-01", OccurrenceState.CREATED, "t-dec"))

        model(read(recent = recent, live = setOf(TransactionId("t-dec")))).dates shouldBe
            listOf(DateRow("date:2026-12-01", "1 Dec · Added", DateTarget.OpenTransaction(TransactionId("t-dec"))))
    }

    @Test
    fun `a created date whose transaction was deleted reads Added then deleted and opens nothing`() {
        val recent = listOf(occurrence("2026-12-01", OccurrenceState.CREATED, "t-dec"))

        model(read(recent = recent, live = emptySet())).dates shouldBe
            listOf(DateRow("date:2026-12-01", "1 Dec · Added, then deleted", DateTarget.None))
    }

    @Test
    fun `a deleted transaction is told apart per date, not for the whole list`() {
        val recent =
            listOf(
                occurrence("2026-12-01", OccurrenceState.CREATED, "t-dec"),
                occurrence("2026-11-01", OccurrenceState.CREATED, "t-nov"),
            )

        val dates = model(read(recent = recent, live = setOf(TransactionId("t-nov")))).dates

        dates.map { it.text } shouldBe listOf("1 Dec · Added, then deleted", "1 Nov · Added")
    }

    @Test
    fun `a skipped date reads Skipped and a waiting one opens the sheet`() {
        val recent =
            listOf(
                occurrence("2026-12-01", OccurrenceState.PENDING),
                occurrence("2026-11-01", OccurrenceState.SKIPPED),
            )

        model(read(recent = recent)).dates shouldBe
            listOf(
                DateRow("date:2026-12-01", "1 Dec · Waiting", DateTarget.OpenSheet(LocalDate.of(2026, 12, 1))),
                DateRow("date:2026-11-01", "1 Nov · Skipped", DateTarget.None),
            )
    }

    @Test
    fun `the dates keep the order core gave them, newest first`() {
        val recent =
            listOf(
                occurrence("2026-12-01", OccurrenceState.SKIPPED),
                occurrence("2026-10-01", OccurrenceState.SKIPPED),
                occurrence("2026-11-01", OccurrenceState.SKIPPED),
            )

        model(read(recent = recent)).dates.map { it.key } shouldBe
            listOf("date:2026-12-01", "date:2026-10-01", "date:2026-11-01")
    }
}
