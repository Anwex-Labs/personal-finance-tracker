package dev.imagh.pft.app.ui.home

import dev.imagh.pft.app.ui.common.MoneySemantic
import dev.imagh.pft.app.ui.common.MoneyTone
import dev.imagh.pft.app.ui.common.RowAmount
import dev.imagh.pft.app.ui.recurring.RecurringFixtures
import dev.imagh.pft.app.ui.recurring.RecurringFixtures.rule
import dev.imagh.pft.app.ui.recurring.RecurringFixtures.today
import dev.imagh.pft.app.ui.recurring.RecurringRowMapper
import dev.imagh.pft.app.ui.recurring.RecurringTexts
import dev.imagh.pft.app.ui.recurring.ScheduleWords
import dev.imagh.pft.app.ui.recurring.SheetWords
import dev.imagh.pft.app.ui.recurring.StatusWords
import dev.imagh.pft.ledger.category.Category
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.money.Paise
import dev.imagh.pft.recurring.DueItem
import dev.imagh.pft.recurring.HomeUpcoming
import dev.imagh.pft.recurring.RuleMode
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/**
 * [UpcomingRowMapper] and [UpcomingState] (slice E E4f, plan ED13, ED15, ED16): what Home's Upcoming rows say. Pure
 * over hand-built rules, with plain English words standing in for the string resources (the real wording is pinned by
 * `UpcomingWordsTest`). Today is 8 Dec 2026.
 */
class UpcomingRowMapperTest {
    private val texts =
        RecurringTexts(
            schedule =
                ScheduleWords(
                    every = { frequency, count -> "Every $count $frequency" },
                    date = { date, _ ->
                        "${date.dayOfMonth} ${date.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)}"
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
            sheet = SheetWords({ it }, { it.name }, { it.name }),
            activeCount = { "$it active" },
        )
    private val words =
        UpcomingWords(
            row = texts,
            title = "Upcoming",
            seeAll = "See all",
            seeAllCount = { "See all ($it)" },
            inDays = { if (it == 1) "in 1 day" else "in $it days" },
        )
    private val food = RecurringFixtures.category()
    private val categories = mapOf(food.meta.id to food)

    private fun waiting(
        name: String = "Rent",
        date: LocalDate = LocalDate.of(2026, 12, 1),
        mode: RuleMode = RuleMode.CONFIRM,
    ) = DueItem(rule(name, mode = mode), date, overdue = date < today, blocked = mode == RuleMode.AUTO)

    private fun soon(
        name: String = "Netflix",
        date: LocalDate = LocalDate.of(2026, 12, 11),
        rupees: Long = 649,
    ) = DueItem(rule(name, rupees = rupees), date, overdue = false, blocked = false)

    private fun rows(
        vararg items: DueItem,
        total: Int = items.size,
        onOpen: (DueItem) -> Unit = {},
    ) = UpcomingRowMapper.rows(UpcomingState(items.toList(), total), today, words, categories, onOpen)

    // ---- the state ----

    @Test
    fun `the state lists the waiting rows then the upcoming ones and keeps core's total`() {
        val rent = waiting("Rent")
        val netflix = soon("Netflix")

        val state = UpcomingState.of(HomeUpcoming(needsYou = listOf(rent), upcoming = listOf(netflix), total = 6))

        state.items shouldContainExactly listOf(rent, netflix)
        state.total shouldBe 6
        state.shown shouldBe true
    }

    @Test
    fun `a state with nothing in it is not shown`() {
        UpcomingState.of(HomeUpcoming(emptyList(), emptyList(), 0)).shown shouldBe false
        UpcomingState().shown shouldBe false
    }

    // ---- rows ----

    @Test
    fun `an overdue waiting date is the Needs you row of the Recurring screen, word for word`() {
        val item = waiting(date = LocalDate.of(2026, 12, 1))

        val row = rows(item).single()

        val expected = RecurringRowMapper.needsYouRow(item, today, texts, food, onClick = null)
        row.copy(onClick = null) shouldBe expected
        row.title shouldBe "Rent"
        row.supporting shouldBe "Due 1 Dec"
        row.badge?.label shouldBe "Overdue"
        row.badge?.tone shouldBe MoneyTone.Warning
        row.trailing shouldBe RowAmount(Paise(2_500_000), MoneySemantic.Expense)
    }

    @Test
    fun `a blocked automatic date keeps its reason, as on the Recurring screen`() {
        val item = waiting(mode = RuleMode.AUTO)

        rows(item).single().supporting shouldBe "Due 1 Dec · Couldn't add automatically"
    }

    @Test
    fun `a date due in three days says so and has no chip`() {
        val row = rows(soon(date = LocalDate.of(2026, 12, 11))).single()

        row.supporting shouldBe "Due 11 Dec · in 3 days"
        row.badge shouldBe null
        row.trailing shouldBe RowAmount(Paise(64_900), MoneySemantic.Expense)
    }

    @Test
    fun `a date due tomorrow says in one day`() {
        rows(soon(date = LocalDate.of(2026, 12, 9))).single().supporting shouldBe "Due 9 Dec · in 1 day"
    }

    @Test
    fun `a date due today has the Today chip and no distance`() {
        val row = rows(soon(date = today)).single()

        row.supporting shouldBe "Due 8 Dec"
        row.badge?.label shouldBe "Today"
    }

    @Test
    fun `an overdue date never says how far off it is`() {
        rows(waiting(date = LocalDate.of(2026, 12, 7))).single().supporting shouldBe "Due 7 Dec"
    }

    @Test
    fun `rows keep the state's order and each has its own key, even for one rule on two dates`() {
        val first = soon("Gym", LocalDate.of(2026, 12, 9))
        val second = soon("Gym", LocalDate.of(2026, 12, 10))
        val other = waiting("Rent")

        val result = rows(other, first, second)

        result.map { it.title } shouldContainExactly listOf("Rent", "Gym", "Gym")
        result.map { it.key }.toSet().size shouldBe 3
    }

    @Test
    fun `tapping a row opens the sheet for its own date`() {
        val opened = mutableListOf<DueItem>()
        val rent = waiting("Rent")
        val netflix = soon("Netflix")

        val result = rows(rent, netflix, onOpen = { opened += it })
        result[1].onClick!!()
        result[0].onClick!!()

        opened shouldContainExactly listOf(netflix, rent)
    }

    @Test
    fun `a rule whose category is not known is drawn with the generic glyph`() {
        val withCategory = rows(soon()).single().glyph
        val without =
            UpcomingRowMapper
                .rows(UpcomingState(listOf(soon()), 1), today, words, emptyMap<CategoryId, Category>(), {})
                .single()
                .glyph

        (without == withCategory) shouldBe false
    }

    // ---- See all ----

    @Test
    fun `See all shows the count when more dates wait than rows are shown`() {
        val state = UpcomingState(listOf(waiting("A"), waiting("B"), waiting("C")), total = 4)

        UpcomingRowMapper.seeAll(state, words) shouldBe "See all (4)"
    }

    @Test
    fun `See all is plain when every date is already shown`() {
        val state = UpcomingState(listOf(waiting("A"), soon("B")), total = 2)

        UpcomingRowMapper.seeAll(state, words) shouldBe "See all"
    }
}
