package dev.imagh.pft.ledger.goal

import dev.imagh.pft.ledger.entity.EntityMeta
import dev.imagh.pft.ledger.ids.DeviceId
import dev.imagh.pft.ledger.ids.GoalId
import dev.imagh.pft.ledger.ids.UserId
import dev.imagh.pft.money.Paise
import java.time.Instant
import java.time.LocalDate

/** A date by year, month and day, short enough for tables of cases. */
internal fun date(
    year: Int,
    month: Int,
    day: Int,
): LocalDate = LocalDate.of(year, month, day)

/**
 * A goal with the pieces a test cares about; the rest is a valid ₹1,00,000 goal with no date. Built straight
 * through the constructor, so a test can hand it parts the service would refuse.
 */
internal fun aGoal(
    name: String = "Emergency fund",
    targetAmount: Paise = Paise(1_00_000_00),
    targetDate: LocalDate? = null,
    savedBeforeTracking: Paise = Paise.ZERO,
    id: String = "g1",
): Goal =
    Goal(
        EntityMeta(GoalId(id), Instant.EPOCH, Instant.EPOCH, UserId("u1"), DeviceId("d1")),
        name,
        targetAmount,
        targetDate,
        savedBeforeTracking,
    )

/** A draft of the same goal [aGoal] builds, with the pieces a test cares about changed. */
internal fun aGoalDraft(
    name: String = "Emergency fund",
    targetAmount: Paise = Paise(1_00_000_00),
    targetDate: LocalDate? = null,
    savedBeforeTracking: Paise = Paise.ZERO,
): GoalDraft = GoalDraft(name, targetAmount, targetDate, savedBeforeTracking)
