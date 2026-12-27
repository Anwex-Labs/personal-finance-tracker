package dev.imagh.pft.app.ui.goals

import dev.imagh.pft.app.ui.common.MoneyTone
import dev.imagh.pft.app.ui.goals.GoalFixtures.detailRead
import dev.imagh.pft.app.ui.transactions.EntryFixtures
import dev.imagh.pft.app.ui.transactions.RowTexts
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.TextStyle
import java.util.Locale

/**
 * [GoalDetailMapper] (slice G5c, plan GD6, GD12): the words and figures of a goal's detail. Pure over hand-built
 * reads, with plain English stand-ins for the string resources (the real wording is pinned by
 * `GoalDetailTextsTest`). The mapper does no arithmetic on money: what is saved, what is left, the monthly pace and
 * the meter's shares are core's `GoalProgress`, drawn as they are.
 */
class GoalDetailMapperTest {
    private val texts =
        GoalTexts(
            row =
                GoalRowWords(
                    savedOf = { saved, target -> "$saved of $target" },
                    by = { "by month $it" },
                    percent = { "$it%" },
                    unverified = { "$it unverified" },
                    reached = "Reached",
                ),
            meter = GoalMeterWords(plain = "Meter", withUnverified = "Meter with unverified"),
            activeCount = { "$it active" },
            noneYet = "None yet",
        )

    private fun day(date: LocalDate) =
        "${date.dayOfMonth} ${date.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)} ${date.year}"

    private val words =
        GoalDetailWords(
            line =
                GoalLineWords(
                    toGo = { "$it to go" },
                    by = { "by ${day(it)}" },
                    aMonth = { "$it a month" },
                    datePassed = "Target date passed",
                ),
            ofTarget = { "of $it" },
            savedBefore = { "Includes $it saved before tracking" },
            archived = "Archived",
            contributions =
                ContributionWords(
                    earlier = { "and $it earlier" },
                    empty = "Add a transaction",
                    day = { date, today -> if (date.year == today.year) "${date.dayOfMonth} short" else day(date) },
                ),
        )

    private fun model(read: GoalDetailRead) = GoalDetailMapper.model(read, texts, words)

    private val march = LocalDate.of(2027, 3, 31)

    private fun entry(id: String) = EntryFixtures.single(EntryFixtures.txn(id))

    // ---- the header ----

    @Test
    fun `the title is the name, the hero what is saved and under it the target`() {
        val model = model(detailRead(name = "Emergency fund", target = 100_000, saved = 55_000))

        model.title shouldBe "Emergency fund"
        model.saved.value shouldBe 5_500_000
        model.ofTarget shouldBe "of ₹1,00,000.00"
        model.reached shouldBe false
    }

    @Test
    fun `an active goal has no subtitle and an archived one reads Archived`() {
        val active = model(detailRead())
        val archived = model(detailRead(archived = true))

        active.subtitle shouldBe null
        active.archived shouldBe false
        archived.subtitle shouldBe "Archived"
        archived.archived shouldBe true
    }

    // ---- the line under the meter ----

    @Test
    fun `while saving with a date to come it reads the percentage, what is left, the day and the pace`() {
        val read =
            detailRead(
                target = 100_000,
                saved = 55_000,
                unverified = 4_000,
                verifiedBps = 5_100,
                unverifiedBps = 400,
                by = march,
                perMonth = 11_250,
            )

        model(read).progress shouldBe "55% · ₹45,000.00 to go · by 31 Mar 2027 · ₹11,250.00 a month"
    }

    @Test
    fun `without a target date it reads the percentage and what is left only`() {
        model(detailRead(target = 30_000, saved = 0, verifiedBps = 0)).progress shouldBe "0% · ₹30,000.00 to go"
    }

    @Test
    fun `a target date gone by reads Target date passed in place of the date`() {
        val read =
            detailRead(
                target = 60_000,
                saved = 18_000,
                verifiedBps = 3_000,
                by = LocalDate.of(2026, 10, 31),
                targetPassed = true,
            )

        model(read).progress shouldBe "30% · ₹42,000.00 to go · Target date passed"
    }

    @Test
    fun `a reached goal reads Reached alone, even with a target date`() {
        val read = detailRead(target = 80_000, saved = 85_000, verifiedBps = 10_000, by = march, reached = true)

        model(read).progress shouldBe "Reached"
        model(read).reached shouldBe true
    }

    // ---- the note under the hero ----

    @Test
    fun `the note names what was saved before tracking and what is unverified`() {
        val read = detailRead(saved = 55_000, before = 40_000, unverified = 4_000)

        model(read).note shouldBe "Includes ₹40,000.00 saved before tracking · ₹4,000.00 unverified"
    }

    @Test
    fun `the note leaves out the part that is zero and is absent when both are`() {
        model(detailRead(before = 40_000)).note shouldBe "Includes ₹40,000.00 saved before tracking"
        model(detailRead(unverified = 4_000)).note shouldBe "₹4,000.00 unverified"
        model(detailRead()).note shouldBe null
    }

    // ---- the meter ----

    @Test
    fun `the meter is neutral while saving, carries both shares and names the unverified part in words`() {
        val meter = model(detailRead(unverified = 4_000, verifiedBps = 5_100, unverifiedBps = 400)).meter

        meter.verifiedBps shouldBe 5_100
        meter.unverifiedBps shouldBe 400
        meter.tone shouldBe MoneyTone.Neutral
        meter.thresholdBps shouldBe null
        meter.label shouldBe "Meter with unverified"
    }

    @Test
    fun `the meter of a reached goal is full and positive`() {
        val meter = model(detailRead(verifiedBps = 10_000, reached = true)).meter

        meter.verifiedBps shouldBe 10_000
        meter.tone shouldBe MoneyTone.Positive
        meter.label shouldBe "Meter"
    }

    // ---- the contributions ----

    @Test
    fun `the contributions are handed on in the order read`() {
        val entries = listOf(entry("b"), EntryFixtures.transfer(), entry("a"))

        val model = model(detailRead(entries = entries))

        model.contributions shouldBe entries
        model.empty shouldBe null
        model.earlier shouldBe null
    }

    @Test
    fun `contributions past the ones listed are counted as earlier`() {
        model(detailRead(entries = listOf(entry("a")), count = 3)).earlier shouldBe "and 2 earlier"
    }

    @Test
    fun `a goal with no contributions says how to add one`() {
        val model = model(detailRead())

        model.contributions.shouldBeEmpty()
        model.empty shouldBe "Add a transaction"
        model.earlier shouldBe null
    }

    // ---- the rows ----

    private val rowTexts =
        RowTexts(
            items = { "$it items" },
            typeLabel = { it.name },
            uncategorised = "Uncategorised",
            unknown = "Unknown",
            partOf = { "of $it" },
        )

    private fun style(zone: ZoneId) = ContributionStyle(rowTexts, words.contributions, zone, LocalDate.of(2026, 12, 8))

    private fun dated(
        at: String,
        zone: ZoneId,
    ): String? {
        val entry = EntryFixtures.single(EntryFixtures.txn("a").copy(occurredAt = Instant.parse(at)))
        return GoalDetailMapper.row(entry, EntryFixtures.names, style(zone), onClick = {}).date
    }

    @Test
    fun `a row carries its day in the user's zone, with the year only for another year`() {
        dated("2026-12-04T20:00:00Z", ZoneOffset.UTC) shouldBe "4 short"
        dated("2026-12-04T20:00:00Z", ZoneId.of("Asia/Kolkata")) shouldBe "5 short"
        dated("2025-11-14T06:00:00Z", ZoneOffset.UTC) shouldBe "14 Nov 2025"
    }

    @Test
    fun `a transfer's row is dated by its outgoing leg and opens on a tap`() {
        var opened = 0
        val transfer = EntryFixtures.transfer()

        val row = GoalDetailMapper.row(transfer, EntryFixtures.names, style(ZoneOffset.UTC), onClick = { opened++ })
        row.onClick?.invoke()

        row.date shouldNotBe null
        row.category shouldBe null
        opened shouldBe 1
    }
}
