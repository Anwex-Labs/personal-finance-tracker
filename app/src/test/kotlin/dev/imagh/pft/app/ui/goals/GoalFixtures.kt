package dev.imagh.pft.app.ui.goals

import dev.imagh.pft.app.ui.transactions.EntryFixtures
import dev.imagh.pft.ledger.audit.AuditEntry
import dev.imagh.pft.ledger.audit.AuditLog
import dev.imagh.pft.ledger.entity.EntityMeta
import dev.imagh.pft.ledger.goal.Goal
import dev.imagh.pft.ledger.goal.GoalDetail
import dev.imagh.pft.ledger.goal.GoalProgress
import dev.imagh.pft.ledger.goal.GoalSummary
import dev.imagh.pft.ledger.ids.DeviceId
import dev.imagh.pft.ledger.ids.GoalId
import dev.imagh.pft.ledger.ids.UserId
import dev.imagh.pft.ledger.query.LedgerEntry
import dev.imagh.pft.money.Paise
import java.time.Instant
import java.time.LocalDate

/** Hand-built goals and their progress for the Goals row and detail tests: fake data only, no repositories. */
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

    /**
     * A detail read of one goal, amounts in rupees. As on [summary], core's figures are stated as given. [before] is
     * the goal's amount saved before tracking, [count] how many contributions the goal has in all.
     */
    @Suppress("LongParameterList")
    fun detailRead(
        name: String = "Emergency fund",
        target: Long = 100_000,
        saved: Long = 10_000,
        unverified: Long = 0,
        before: Long = 0,
        by: LocalDate? = null,
        verifiedBps: Int = 1_000,
        unverifiedBps: Int = 0,
        reached: Boolean = false,
        perMonth: Long? = null,
        targetPassed: Boolean = false,
        archived: Boolean = false,
        entries: List<LedgerEntry> = emptyList(),
        count: Int = entries.size,
    ): GoalDetailRead {
        val (goal, progress) = summary(name, target, saved, unverified, by, verifiedBps, unverifiedBps, reached)
        return GoalDetailRead(
            detail =
                GoalDetail(
                    goal =
                        goal.copy(
                            meta = goal.meta.copy(archivedAt = created.takeIf { archived }),
                            savedBeforeTracking = Paise(before * 100),
                        ),
                    progress = progress.copy(perMonth = perMonth?.let { Paise(it * 100) }, targetPassed = targetPassed),
                    contributions = emptyList(),
                    contributionCount = count,
                ),
            contributions = entries,
            names = EntryFixtures.names,
        )
    }
}

/** The real audit log until a test sets [failure]; then every append throws it and Room rolls the write back. */
internal class FailingAudit(
    private val real: AuditLog,
) : AuditLog {
    var failure: Throwable? = null

    override suspend fun append(entry: AuditEntry) {
        failure?.let { throw it }
        real.append(entry)
    }
}
