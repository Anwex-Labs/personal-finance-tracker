package dev.imagh.pft.app.ui.goals

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.imagh.pft.app.ui.common.MomentWords
import dev.imagh.pft.app.ui.transactions.HistoryFixtures
import dev.imagh.pft.ledger.audit.AuditAction
import io.kotest.matchers.shouldBe
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The goal history's real words (slice G5d, plan GD8), through [GoalHistoryMapper]. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GoalHistoryTextsTest {
    private val resources = ApplicationProvider.getApplicationContext<Context>().resources
    private val moment = MomentWords(date = { "a day" }, time = { "a time" }, byline = { u, d -> "$u, $d" })
    private val texts = goalHistoryTexts(resources, moment)

    private fun shown(
        action: AuditAction,
        vararg changes: Pair<String, Pair<String?, String?>>,
    ) = GoalHistoryMapper
        .toHistory(
            listOf(HistoryFixtures.entry("e1", "2026-11-01T06:00:00Z", "goal" to "g-1", action, *changes)),
            HistoryFixtures.names,
            texts,
        ).single()

    @Test
    fun `the titles read as written in the plan`() {
        AuditAction.entries.filter { it != AuditAction.UPDATE }.associateWith { shown(it).title } shouldBe
            mapOf(
                AuditAction.CREATE to "Created",
                AuditAction.DELETE to "Deleted",
                AuditAction.RESTORE to "Restored",
                AuditAction.ARCHIVE to "Archived",
                AuditAction.UNARCHIVE to "Unarchived",
            )
        shown(AuditAction.UPDATE, "name" to ("A" to "B")).title shouldBe "Edited"
    }

    @Test
    fun `the labels, the dates, none and unknown read as written in the plan`() {
        shown(
            AuditAction.UPDATE,
            "name" to ("A" to "B"),
            "target_amount" to ("10000000" to "15000000"),
            "target_date" to (null to "2027-03-31"),
            "saved_before_tracking" to ("x" to "100"),
        ).changes shouldBe
            listOf(
                "Name A → B",
                "Target ₹1,00,000.00 → ₹1,50,000.00",
                "Target date none → Mar 31, 2027",
                "Already saved unknown → ₹1.00",
            )
        shown(AuditAction.UPDATE, "target_date" to ("2027-03-31" to null)).changes shouldBe
            listOf("Target date removed")
        shown(AuditAction.CREATE, "target_amount" to (null to "100")).changes shouldBe listOf("Target ₹1.00")
    }
}
