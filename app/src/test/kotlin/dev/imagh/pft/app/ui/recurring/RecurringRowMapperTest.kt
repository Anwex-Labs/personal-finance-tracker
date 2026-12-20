package dev.imagh.pft.app.ui.recurring

import dev.imagh.pft.app.ui.common.EntityRow
import dev.imagh.pft.app.ui.common.GlyphSource
import dev.imagh.pft.app.ui.common.MoneySemantic
import dev.imagh.pft.app.ui.common.MoneyTone
import dev.imagh.pft.app.ui.common.RowAmount
import dev.imagh.pft.app.ui.recurring.RecurringFixtures.rule
import dev.imagh.pft.app.ui.recurring.RecurringFixtures.today
import dev.imagh.pft.app.ui.theme.PftSymbol
import dev.imagh.pft.ledger.category.CategoryColour
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.DueItem
import dev.imagh.pft.recurring.ProblemState
import dev.imagh.pft.recurring.RuleKind
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.RuleStatus
import dev.imagh.pft.recurring.RuleSummary
import dev.imagh.pft.recurring.TemplateRecord
import dev.imagh.pft.recurring.schedule.Frequency
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/**
 * [RecurringRowMapper] (slice E E4b, plan ED16): what a rule and a waiting date look like as rows of the shared
 * list. Pure over hand-built rules, with plain English words standing in for the string resources (the real wording
 * is pinned by `RecurringTextsTest` and the flow test). The stand-in for "every" does not pluralise: it prints the
 * frequency and the count it was given, so these tests prove the mapper passes the rule's own schedule through.
 */
class RecurringRowMapperTest {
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

    private val food = RecurringFixtures.category()

    private fun due(
        name: String = "Rent",
        date: LocalDate = LocalDate.of(2026, 12, 1),
        mode: RuleMode = RuleMode.CONFIRM,
        blocked: Boolean = false,
    ) = DueItem(rule(name, mode = mode), date, overdue = date < today, blocked = blocked)

    private fun needsYou(item: DueItem) = RecurringRowMapper.needsYouRow(item, today, texts, food, onClick = {})

    private fun active(summary: RuleSummary) = RecurringRowMapper.activeRow(summary, today, texts, food, onClick = {})

    private fun inactive(summary: RuleSummary) =
        RecurringRowMapper.inactiveRow(summary, today, texts, food, onClick = {})

    // ---- frequency ----

    @Test
    fun `the schedule words get the rule's own frequency and every`() {
        val cases =
            listOf(
                Frequency.DAILY to 1,
                Frequency.WEEKLY to 2,
                Frequency.MONTHLY to 3,
                Frequency.YEARLY to 12,
            )
        for ((frequency, every) in cases) {
            val summary = RuleSummary(rule(frequency = frequency, every = every), LocalDate.of(2027, 1, 1))
            active(summary).supporting!! shouldContain "Every $every $frequency"
        }
    }

    // ---- Needs you ----

    @Test
    fun `an overdue waiting date reads its name, the due date and an Overdue chip with the amount`() {
        val row = needsYou(due(date = LocalDate.of(2026, 12, 1)))

        row.title shouldBe "Rent"
        row.supporting shouldBe "Due 1 Dec"
        row.badge!!.label shouldBe "Overdue"
        row.badge!!.tone shouldBe MoneyTone.Warning
        row.trailing shouldBe RowAmount(Paise(25_000_00), MoneySemantic.Expense)
        row.onClick shouldNotBe null
    }

    @Test
    fun `a waiting date due today has a Today chip, neutral`() {
        val row = needsYou(due(date = today))

        row.badge!!.label shouldBe "Today"
        row.badge!!.tone shouldBe MoneyTone.Neutral
        row.supporting shouldBe "Due 8 Dec"
    }

    @Test
    fun `a date in another year says the year`() {
        needsYou(due(date = LocalDate.of(2025, 12, 1))).supporting shouldBe "Due 1 Dec 2025"
    }

    @Test
    fun `a blocked automatic date says in words that it could not be added`() {
        val blocked = needsYou(due(mode = RuleMode.AUTO, blocked = true))
        val asking = needsYou(due(mode = RuleMode.CONFIRM, blocked = false))

        blocked.supporting shouldBe "Due 1 Dec · Couldn't add automatically"
        asking.supporting shouldNotContain "Couldn't"
    }

    @Test
    fun `two waiting dates of one rule are two rows with their own keys, and not the key of its active row`() {
        val first = needsYou(due(date = LocalDate.of(2026, 11, 1)))
        val second = needsYou(due(date = LocalDate.of(2026, 12, 1)))
        val activeRow = active(RuleSummary(rule(), LocalDate.of(2027, 1, 1)))

        setOf(first.key, second.key, activeRow.key) shouldHaveSize 3
    }

    // ---- Active ----

    @Test
    fun `an ask-first rule reads its schedule, next date and that it asks you`() {
        val row = active(RuleSummary(rule(), LocalDate.of(2027, 1, 1)))

        row.supporting shouldBe "Every 1 MONTHLY · next 1 Jan 2027 · asks you"
    }

    @Test
    fun `an automatic rule says it adds automatically`() {
        val row = active(RuleSummary(rule(mode = RuleMode.AUTO), LocalDate.of(2026, 12, 20)))

        row.supporting shouldBe "Every 1 MONTHLY · next 20 Dec · adds automatically"
    }

    @Test
    fun `an active rule with no date left says so and leaves the mode out`() {
        val row = active(RuleSummary(rule(mode = RuleMode.AUTO), nextDue = null))

        row.supporting shouldBe "Every 1 MONTHLY · no more dates"
    }

    @Test
    fun `a subscription carries a Subscription badge and a repeating rule has none`() {
        val subscription = rule("Netflix", kind = RuleKind.SUBSCRIPTION)

        active(RuleSummary(subscription, today)).badge!!.label shouldBe "Subscription"
        active(RuleSummary(rule(), today)).badge shouldBe null
    }

    @Test
    fun `an EMI rule carries an EMI badge, a subscription its own, and a repeating rule none`() {
        val kinds = RuleKind.entries.associateWith { active(RuleSummary(rule(kind = it), today)).badge?.label }

        kinds shouldBe mapOf(RuleKind.RECURRING to null, RuleKind.SUBSCRIPTION to "Subscription", RuleKind.EMI to "EMI")
    }

    // ---- Paused and cancelled ----

    @Test
    fun `a paused EMI rule says EMI in words where the status takes the badge`() {
        val emi = rule("Home loan", kind = RuleKind.EMI, status = RuleStatus.PAUSED, since = LocalDate.of(2026, 11, 3))

        inactive(RuleSummary(emi, null)).supporting shouldBe "Every 1 MONTHLY · EMI"
        inactive(RuleSummary(emi, null)).badge!!.label shouldBe "Paused since 3 Nov"
    }

    @Test
    fun `a paused rule says since when, and a cancelled rule says Cancelled`() {
        val paused = rule(status = RuleStatus.PAUSED, since = LocalDate.of(2026, 11, 3))
        val cancelled = rule(status = RuleStatus.CANCELLED, since = LocalDate.of(2026, 11, 3))

        inactive(RuleSummary(paused, null)).badge!!.label shouldBe "Paused since 3 Nov"
        inactive(RuleSummary(cancelled, null)).badge!!.label shouldBe "Cancelled"
    }

    @Test
    fun `an inactive row keeps its schedule and says Subscription in words where a badge is taken`() {
        val subscription =
            rule("Netflix", kind = RuleKind.SUBSCRIPTION, status = RuleStatus.PAUSED, since = LocalDate.of(2026, 11, 3))
        val repeating = rule(status = RuleStatus.CANCELLED, since = LocalDate.of(2026, 11, 3))

        inactive(RuleSummary(subscription, null)).supporting shouldBe "Every 1 MONTHLY · Subscription"
        inactive(RuleSummary(repeating, null)).supporting shouldBe "Every 1 MONTHLY"
    }

    // ---- Amounts and glyphs ----

    @Test
    fun `the amount is the rule's magnitude with the meaning of its type, never a sign of its own`() {
        val cases =
            mapOf(
                TransactionType.EXPENSE to MoneySemantic.Expense,
                TransactionType.INCOME to MoneySemantic.Income,
                TransactionType.TRANSFER to MoneySemantic.Transfer,
            )
        for ((type, semantic) in cases) {
            val rule = rule(type = type, rupees = 1_500)
            RecurringRowMapper.amount(rule) shouldBe RowAmount(Paise(1_500_00), semantic)
            active(RuleSummary(rule, today)).trailing shouldBe RowAmount(Paise(1_500_00), semantic)
        }
    }

    @Test
    fun `a rule over a known category draws that category's glyph, silently`() {
        val glyph = RecurringRowMapper.glyph(rule(), food)

        glyph.source shouldBe GlyphSource.Symbol(PftSymbol.RESTAURANT)
        glyph.colourKey shouldBe CategoryColour.CORAL.key
        glyph.label shouldBe null
    }

    @Test
    fun `a transfer draws the transfer symbol and a rule with no category the repeat symbol`() {
        RecurringRowMapper.glyph(rule(type = TransactionType.TRANSFER), null).source shouldBe
            GlyphSource.Symbol(PftSymbol.TRANSFER)
        RecurringRowMapper.glyph(rule(categoryId = null), null).source shouldBe GlyphSource.Symbol(PftSymbol.REPEAT)
    }

    @Test
    fun `a category that is not the rule's is not used`() {
        val other = RecurringFixtures.category(id = "c-other", name = "Other")

        RecurringRowMapper.glyph(rule(), other).source shouldBe GlyphSource.Symbol(PftSymbol.REPEAT)
    }

    // ---- TalkBack: each thing is said once ----

    @Test
    fun `no row repeats its name or its chip in its second line, and no glyph speaks`() {
        val netflix = rule("Netflix", kind = RuleKind.SUBSCRIPTION, mode = RuleMode.AUTO)
        val paused = rule("Gym", status = RuleStatus.PAUSED, since = LocalDate.of(2026, 11, 3))
        val rows: List<EntityRow> =
            listOf(
                needsYou(due("Rent", mode = RuleMode.AUTO, blocked = true)),
                needsYou(due("Rent", date = today)),
                active(RuleSummary(netflix, LocalDate.of(2027, 1, 1))),
                inactive(RuleSummary(paused, null)),
            )

        for (row in rows) {
            row.glyph!!.label shouldBe null
            row.supporting!! shouldNotContain row.title
            row.badge?.let { row.supporting!! shouldNotContain it.label }
        }
    }

    // ---- Sheet and screen words ----

    @Test
    fun `a blocked date's reason names every unusable record once, in a fixed order`() {
        val reasons =
            setOf(
                BlockedReason(TemplateRecord.TAG, ProblemState.DELETED),
                BlockedReason(TemplateRecord.CATEGORY, ProblemState.ARCHIVED),
                BlockedReason(TemplateRecord.ACCOUNT, ProblemState.ARCHIVED),
            )

        RecurringRowMapper.blockedMessage(reasons, texts) shouldBe
            "Couldn't add automatically: account archived; category archived; tag deleted"
    }

    @Test
    fun `the screen subtitle counts the active rules`() {
        RecurringRowMapper.subtitle(3, texts) shouldBe "3 active"
    }
}
