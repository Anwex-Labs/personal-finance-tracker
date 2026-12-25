package dev.imagh.pft.app.ui.goals

import dev.imagh.pft.ledger.entity.EntityMeta
import dev.imagh.pft.ledger.goal.Goal
import dev.imagh.pft.ledger.goal.GoalProgress
import dev.imagh.pft.ledger.goal.GoalSummary
import dev.imagh.pft.ledger.ids.DeviceId
import dev.imagh.pft.ledger.ids.GoalId
import dev.imagh.pft.ledger.ids.UserId
import dev.imagh.pft.money.Paise
import java.time.Instant
import java.time.LocalDate

/** Hand-built goals and their progress for the Goals row tests: fake data only, no repositories. */
internal object GoalFixtures {
    private val created = Instant.parse("2026-11-01T00:00:00Z")

    /**
     * A goal and its progress. The mapper draws core's figures, so they are stated here as given and need not agree
     * with each other: a test can tell which one a row was drawn from.
     */
    @Suppress("LongParameterList")
    fun summary(
        name: String = "Emergency fund",
        target: Long = 100_000,
        saved: Long = 10_000,
        unverified: Long = 0,
        by: LocalDate? = null,
        verifiedBps: Int = 1_000,
        unverifiedBps: Int = 0,
        reached: Boolean = false,
    ): GoalSummary =
        GoalSummary(
            Goal(
                meta = EntityMeta(GoalId("g-$name"), created, created, UserId("u"), DeviceId("d")),
                name = name,
                targetAmount = Paise(target * 100),
                targetDate = by,
                savedBeforeTracking = Paise.ZERO,
            ),
            GoalProgress(
                savedVerified = Paise((saved - unverified) * 100),
                savedUnverified = Paise(unverified * 100),
                saved = Paise(saved * 100),
                left = Paise(maxOf(0, target - saved) * 100),
                reached = reached,
                verifiedBps = verifiedBps,
                unverifiedBps = unverifiedBps,
                monthsLeft = null,
                perMonth = null,
                targetPassed = false,
            ),
        )
}
