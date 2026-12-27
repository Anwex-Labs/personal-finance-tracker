package dev.imagh.pft.app.ui.goals

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.imagh.pft.app.ui.goals.GoalFixtures.detailRead
import io.kotest.matchers.shouldBe
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/** The goal detail's real words (slice G5c), as the approved mockup has them, through [GoalDetailMapper]. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GoalDetailTextsTest {
    private val resources = ApplicationProvider.getApplicationContext<Context>().resources
    private val texts = goalTexts(resources)
    private val words = goalDetailWords(resources)

    private fun model(read: GoalDetailRead) = GoalDetailMapper.model(read, texts, words)

    @Test
    fun `the header, line and note of a goal being saved for read as approved`() {
        val model =
            model(
                detailRead(
                    saved = 55_000,
                    before = 40_000,
                    unverified = 4_000,
                    verifiedBps = 5_100,
                    unverifiedBps = 400,
                    by = LocalDate.of(2027, 3, 31),
                    perMonth = 11_250,
                    archived = true,
                    count = 26,
                ),
            )

        model.subtitle shouldBe "Archived"
        model.ofTarget shouldBe "of ₹1,00,000.00"
        model.progress shouldBe "55% · ₹45,000.00 to go · by Mar 31, 2027 · ₹11,250.00 a month"
        model.note shouldBe "Includes ₹40,000.00 saved before tracking · ₹4,000.00 unverified"
        model.earlier shouldBe "and 26 earlier"
    }

    @Test
    fun `a passed date, a reached goal and no contributions have their fixed words`() {
        model(detailRead(target = 60_000, saved = 18_000, verifiedBps = 3_000, targetPassed = true)).progress shouldBe
            "30% · ₹42,000.00 to go · Target date passed"
        model(detailRead(reached = true)).progress shouldBe "Reached"
        model(detailRead()).empty shouldBe "Add a transaction to this goal from its detail"
    }

    @Test
    fun `a contribution's day names the year only when it is not this one`() {
        val today = LocalDate.of(2026, 12, 8)

        words.contributions.day(LocalDate.of(2026, 12, 5), today) shouldBe "Dec 5"
        words.contributions.day(LocalDate.of(2025, 11, 14), today) shouldBe "Nov 14, 2025"
    }
}
