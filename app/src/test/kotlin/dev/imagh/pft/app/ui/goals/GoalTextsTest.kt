package dev.imagh.pft.app.ui.goals

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.imagh.pft.app.ui.goals.GoalFixtures.summary
import dev.imagh.pft.ledger.goal.GoalLists
import io.kotest.matchers.shouldBe
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/**
 * The real words of the Goals screen ([goalTexts] over the app's string resources, slice G5a), read through the
 * mapper so each whole line is what the approved mockup words it. The month is written in the phone's order (en-US
 * under Robolectric).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GoalTextsTest {
    private val texts = goalTexts(ApplicationProvider.getApplicationContext<Context>().resources)

    @Test
    fun `a row reads saved of target, the month due, the percentage, the unverified amount and Reached`() {
        val row =
            GoalRowMapper.row(
                summary(
                    saved = 100_000,
                    unverified = 4_000,
                    by = LocalDate.of(2027, 3, 31),
                    verifiedBps = 9_600,
                    unverifiedBps = 400,
                    reached = true,
                ),
                texts,
                onClick = null,
            )

        row.supporting shouldBe "₹1,00,000.00 of ₹1,00,000.00 · by Mar 2027"
        row.trailingText shouldBe "100%"
        row.progressNote shouldBe "₹4,000.00 unverified"
        row.badge!!.label shouldBe "Reached"
        row.progress!!.label shouldBe "Progress meter, part of it unverified"
    }

    @Test
    fun `the meter of verified money alone says only what it is, not the percentage again`() {
        GoalRowMapper.row(summary(), texts, onClick = null).progress!!.label shouldBe "Progress meter"
    }

    @Test
    fun `the subtitle is n active, or None yet with no goals at all`() {
        GoalRowMapper.subtitle(GoalLists(listOf(summary(), summary(name = "B")), emptyList()), texts) shouldBe
            "2 active"
        GoalRowMapper.subtitle(GoalLists(emptyList(), emptyList()), texts) shouldBe "None yet"
    }
}
