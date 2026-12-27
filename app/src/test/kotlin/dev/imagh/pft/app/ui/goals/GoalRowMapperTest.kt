package dev.imagh.pft.app.ui.goals

import dev.imagh.pft.app.ui.common.GlyphSource
import dev.imagh.pft.app.ui.common.MoneyTone
import dev.imagh.pft.app.ui.common.RowBadge
import dev.imagh.pft.app.ui.goals.GoalFixtures.summary
import dev.imagh.pft.app.ui.theme.PftSymbol
import dev.imagh.pft.ledger.goal.GoalLists
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test
import java.time.LocalDate

/**
 * [GoalRowMapper] (slice G5a, plan GD12, GD13): what a goal looks like as a row of the shared list. Pure over
 * hand-built progress, with plain English words standing in for the string resources (the real wording is pinned by
 * `GoalTextsTest`). The mapper does no arithmetic on money: it draws core's `GoalProgress`.
 */
class GoalRowMapperTest {
    private val texts =
        GoalTexts(
            row =
                GoalRowWords(
                    savedOf = { saved, target -> "$saved of $target" },
                    by = { "by ${it.month.name.take(3)} ${it.year}" },
                    percent = { "$it%" },
                    unverified = { "$it unverified" },
                    reached = "Reached",
                ),
            meter = GoalMeterWords(plain = "Meter", withUnverified = "Meter with unverified"),
            activeCount = { "$it active" },
            noneYet = "None yet",
        )

    private fun row(
        summary: dev.imagh.pft.ledger.goal.GoalSummary,
        onClick: (() -> Unit)? = {},
    ) = GoalRowMapper.row(summary, texts, onClick)

    @Test
    fun `a goal with a target date reads its name, saved of target and the month it is due`() {
        val row = row(summary(by = LocalDate.of(2027, 3, 31)))

        row.title shouldBe "Emergency fund"
        row.supporting shouldBe "₹10,000.00 of ₹1,00,000.00 · by MAR 2027"
        row.trailingText shouldBe "10%"
        row.trailing shouldBe null
        row.onClick shouldNotBe null
    }

    @Test
    fun `a goal with no target date reads only saved of target`() {
        row(summary()).supporting shouldBe "₹10,000.00 of ₹1,00,000.00"
    }

    @Test
    fun `its tile is the savings symbol and says nothing`() {
        val glyph = row(summary()).glyph!!

        glyph.source shouldBe GlyphSource.Symbol(PftSymbol.SAVINGS)
        glyph.label shouldBe null
    }

    @Test
    fun `the percentage is both of core's shares together, rounded down`() {
        row(summary(verifiedBps = 5_150, unverifiedBps = 449)).trailingText shouldBe "55%"
    }

    @Test
    fun `a goal with only verified money has a neutral bar with no tick, no note and no Reached pill`() {
        val row = row(summary())

        row.progress!!.verifiedBps shouldBe 1_000
        row.progress!!.unverifiedBps shouldBe 0
        row.progress!!.thresholdBps shouldBe null
        row.progress!!.tone shouldBe MoneyTone.Neutral
        row.progress!!.label shouldBe "Meter"
        row.progressNote shouldBe null
        row.badge shouldBe null
    }

    @Test
    fun `unverified money is hatched, said in words under the meter and named by the meter`() {
        val row = row(summary(saved = 55_000, unverified = 4_000, verifiedBps = 5_100, unverifiedBps = 400))

        row.progress!!.verifiedBps shouldBe 5_100
        row.progress!!.unverifiedBps shouldBe 400
        row.progress!!.label shouldBe "Meter with unverified"
        row.progressNote shouldBe "₹4,000.00 unverified"
        row.supporting shouldBe "₹55,000.00 of ₹1,00,000.00"
    }

    @Test
    fun `unverified money past a full bar is still said, but the meter names no hatched part it does not draw`() {
        val row =
            row(summary(saved = 120_000, unverified = 4_000, verifiedBps = 10_000, unverifiedBps = 0, reached = true))

        row.progressNote shouldBe "₹4,000.00 unverified"
        row.progress!!.label shouldBe "Meter"
    }

    @Test
    fun `a reached goal has a positive Reached pill and a positive bar`() {
        val row = row(summary(saved = 100_000, verifiedBps = 10_000, reached = true))

        row.badge shouldBe RowBadge("Reached", MoneyTone.Positive)
        row.progress!!.tone shouldBe MoneyTone.Positive
        row.trailingText shouldBe "100%"
    }

    @Test
    fun `a row with nowhere to go is not tappable`() {
        row(summary(), onClick = null).onClick shouldBe null
    }

    @Test
    fun `two goals have different keys`() {
        row(summary(name = "A")).key shouldNotBe row(summary(name = "B")).key
    }

    @Test
    fun `the subtitle counts the active goals only`() {
        GoalRowMapper
            .subtitle(GoalLists(listOf(summary(), summary(name = "B")), listOf(summary(name = "C"))), texts)
            .shouldBe("2 active")
        GoalRowMapper.subtitle(GoalLists(emptyList(), listOf(summary())), texts) shouldBe "0 active"
    }

    @Test
    fun `the subtitle is None yet with no goals at all`() {
        GoalRowMapper.subtitle(GoalLists(emptyList(), emptyList()), texts) shouldBe "None yet"
    }
}
