package dev.imagh.pft.recurring

import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.audit.AuditSource
import dev.imagh.pft.ledger.audit.FieldChange
import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.ledger.matchers.shouldHaveAudited
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.recurring.RecurringFixture.Companion.TODAY
import dev.imagh.pft.recurring.fakes.FailingOccurrenceInserts
import dev.imagh.pft.recurring.schedule.Frequency
import dev.imagh.pft.recurring.schedule.RecurrenceSchedule
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import java.time.LocalDate
import java.time.ZoneId

private val KOLKATA: ZoneId = ZoneId.of("Asia/Kolkata")

/** The day the rules in these tests are paused or cancelled; today is [TODAY], 7 Dec 2026, a month later. */
private val STOPPED = day(2026, 11, 7)

/** A daily schedule, so every day of a pause is a due date and an off-by-one shows. */
private fun daily(
    start: LocalDate = day(2026, 10, 1),
    endDate: LocalDate? = null,
    maxCount: Int? = null,
) = RecurrenceSchedule(Frequency.DAILY, 1, start, endDate, maxCount)

private suspend fun RecurringFixture.dailyRule(schedule: RecurrenceSchedule = daily()) =
    create(draft(schedule = schedule))

private fun RecurringFixture.occurrencesOf(rule: RecurringRule) =
    storedOccurrences().filter { it.ruleId == rule.meta.id }.sortedBy { it.dueDate }

private fun RecurringFixture.skippedDates(rule: RecurringRule) =
    occurrencesOf(rule).filter { it.state == OccurrenceState.SKIPPED }.map { it.dueDate }

private fun dates(
    from: LocalDate,
    through: LocalDate,
): List<LocalDate> = generateSequence(from) { it.plusDays(1) }.takeWhile { it <= through }.toList()

/** Pause, resume and cancel: the audited status changes, and the dates inside a pause (plan ED10, §12 Q7). */
class RecurringStatusTest :
    FunSpec({
        context("pause") {
            test("pauses an active rule since today, audited as an update of status and status_since") {
                val f = RecurringFixture.ready()
                val rule = f.dailyRule()
                val before = f.trail.size

                val paused = f.service.pause(rule.meta.id, STOPPED)

                paused.status shouldBe RuleStatus.PAUSED
                paused.statusSince shouldBe STOPPED
                f.service.get(rule.meta.id) shouldBe paused
                f.trail shouldHaveSize before + 1
                f.trail.last().changes shouldBe
                    mapOf(
                        "status" to FieldChange("ACTIVE", "PAUSED"),
                        "status_since" to FieldChange(null, "2026-11-07"),
                    )
                f.trail.shouldHaveAudited(
                    "recurring_rule",
                    rule.meta.id.value,
                    AuditAction.UPDATE,
                    userId = f.me.user.id,
                    source = AuditSource.MANUAL,
                )
            }

            test("pausing a paused rule is a no-op that keeps the first pause date and writes nothing") {
                val f = RecurringFixture.ready()
                val rule = f.dailyRule()
                val paused = f.service.pause(rule.meta.id, STOPPED)
                val before = f.trail.size

                val again = f.service.pause(rule.meta.id, TODAY)

                again shouldBe paused
                f.stored().single() shouldBe paused
                f.trail shouldHaveSize before
            }

            test("a cancelled rule cannot be paused: InvalidRange, no row and no audit entry") {
                val f = RecurringFixture.ready()
                val rule = f.dailyRule()
                f.service.cancel(rule.meta.id, STOPPED)

                f.shouldRefuse<LedgerError.InvalidRange> { f.service.pause(rule.meta.id, TODAY) }
            }

            test("an unknown or a deleted rule is refused, with nothing written") {
                val f = RecurringFixture.ready()
                val rule = f.dailyRule()
                f.service.delete(rule.meta.id)

                f.shouldRefuse<LedgerError.NotFound> { f.service.pause(RecurringRuleId("nope"), TODAY) }
                f.shouldRefuse<LedgerError.Deleted> { f.service.pause(rule.meta.id, TODAY) }
                f.shouldRefuse<LedgerError.Deleted> { f.service.cancel(rule.meta.id, TODAY) }
                f.shouldRefuse<LedgerError.Deleted> { f.service.resume(rule.meta.id, TODAY) }
                f.shouldRefuse<LedgerError.NotFound> { f.service.cancel(RecurringRuleId("nope"), TODAY) }
                f.shouldRefuse<LedgerError.NotFound> { f.service.resume(RecurringRuleId("nope"), TODAY) }
            }
        }

        context("cancel") {
            test("cancels an active rule since today, audited") {
                val f = RecurringFixture.ready()
                val rule = f.dailyRule()
                val before = f.trail.size

                val cancelled = f.service.cancel(rule.meta.id, STOPPED)

                cancelled.status shouldBe RuleStatus.CANCELLED
                cancelled.statusSince shouldBe STOPPED
                f.trail shouldHaveSize before + 1
                f.trail.last().changes shouldBe
                    mapOf(
                        "status" to FieldChange("ACTIVE", "CANCELLED"),
                        "status_since" to FieldChange(null, "2026-11-07"),
                    )
            }

            test("cancelling a paused rule keeps the pause date, because nothing after it was ever due") {
                val f = RecurringFixture.ready()
                val rule = f.dailyRule()
                f.service.pause(rule.meta.id, STOPPED)
                val before = f.trail.size

                val cancelled = f.service.cancel(rule.meta.id, TODAY)

                cancelled.status shouldBe RuleStatus.CANCELLED
                cancelled.statusSince shouldBe STOPPED
                f.trail shouldHaveSize before + 1
                f.trail.last().changes shouldBe mapOf("status" to FieldChange("PAUSED", "CANCELLED"))
            }

            test("cancelling a cancelled rule is a no-op that keeps the first date and writes nothing") {
                val f = RecurringFixture.ready()
                val rule = f.dailyRule()
                val cancelled = f.service.cancel(rule.meta.id, STOPPED)
                val before = f.trail.size

                f.service.cancel(rule.meta.id, TODAY) shouldBe cancelled

                f.stored().single() shouldBe cancelled
                f.trail shouldHaveSize before
            }
        }

        context("resume") {
            test("after a month's pause skips exactly the dates strictly between the pause day and today") {
                val f = RecurringFixture.ready()
                val rule = f.dailyRule()
                f.service.pause(rule.meta.id, STOPPED)
                val before = f.trail.size

                val resumed = f.service.resume(rule.meta.id, TODAY)

                resumed.status shouldBe RuleStatus.ACTIVE
                resumed.statusSince shouldBe null
                // 8 Nov to 6 Dec: not the pause day (7 Nov, handled by catch-up before) and not today (7 Dec).
                f.skippedDates(rule) shouldContainExactly dates(day(2026, 11, 8), day(2026, 12, 6))
                f.occurrencesOf(rule) shouldHaveSize 29
                // One update of the rule and one create per skipped date, nothing else, all by the user.
                val written = f.trail.drop(before)
                written shouldHaveSize 30
                written.first().changes shouldBe
                    mapOf(
                        "status" to FieldChange("PAUSED", "ACTIVE"),
                        "status_since" to FieldChange("2026-11-07", null),
                    )
                val skips = written.drop(1)
                skips.forEach {
                    it.entityType shouldBe "recurring_occurrence"
                    it.action shouldBe AuditAction.CREATE
                    it.source shouldBe AuditSource.MANUAL
                    it.userId shouldBe f.me.user.id
                    it.changes["state"] shouldBe FieldChange(null, "SKIPPED")
                }
                skips.map { it.entityId }.toSet() shouldBe f.occurrencesOf(rule).map { it.meta.id.value }.toSet()
            }

            test("leaves today's date to catch-up, which then waits for the user as it does for any rule") {
                val f = RecurringFixture.ready()
                val rule = f.dailyRule()
                f.catchUp.catchUp(STOPPED, KOLKATA) shouldBe CatchUpResult(0, 38, 0, 0) // 1 Oct to 7 Nov
                f.service.pause(rule.meta.id, STOPPED)
                f.service.resume(rule.meta.id, TODAY)

                f.occurrencesOf(rule).none { it.dueDate == TODAY } shouldBe true
                val result = f.catchUp.catchUp(TODAY, KOLKATA)

                result shouldBe CatchUpResult(created = 0, pending = 1, blocked = 0, failedRules = 0)
                f.occurrencesOf(rule).last().let { it.dueDate to it.state } shouldBe (TODAY to OccurrenceState.PENDING)
                f.occurrencesOf(rule) shouldHaveSize 68 // 38 waiting, 29 skipped, today
            }

            test("a cancelled rule resumes the same way, from the day it was cancelled") {
                val f = RecurringFixture.ready()
                val rule = f.dailyRule()
                f.service.cancel(rule.meta.id, STOPPED)

                val resumed = f.service.resume(rule.meta.id, TODAY)

                resumed.status shouldBe RuleStatus.ACTIVE
                resumed.statusSince shouldBe null
                f.skippedDates(rule) shouldContainExactly dates(day(2026, 11, 8), day(2026, 12, 6))
            }

            test("a rule cancelled from a pause counts from the pause date, not the cancel date") {
                val f = RecurringFixture.ready()
                val rule = f.dailyRule()
                f.service.pause(rule.meta.id, STOPPED)
                f.service.cancel(rule.meta.id, day(2026, 12, 1))

                f.service.resume(rule.meta.id, TODAY)

                f.skippedDates(rule) shouldContainExactly dates(day(2026, 11, 8), day(2026, 12, 6))
            }

            test("does not touch a date that already has a row, whatever its state") {
                val f = RecurringFixture.ready()
                val rule = f.dailyRule()

                fun row(
                    date: LocalDate,
                    state: OccurrenceState,
                ) = anOccurrence(
                    id = RecurringIds.occurrence(rule.meta.id, date).value,
                    ruleId = rule.meta.id.value,
                    dueDate = date,
                    state = state,
                )
                val waiting = row(day(2026, 11, 10), OccurrenceState.PENDING)
                val skipped = row(day(2026, 11, 20), OccurrenceState.SKIPPED)
                f.service.pause(rule.meta.id, STOPPED)
                f.occurrenceRepository.insert(waiting)
                f.occurrenceRepository.insert(skipped)
                val before = f.trail.size

                f.service.resume(rule.meta.id, TODAY)

                val rows = f.occurrencesOf(rule)
                rows.first { it.dueDate == waiting.dueDate } shouldBe waiting
                rows.first { it.dueDate == skipped.dueDate } shouldBe skipped
                rows shouldHaveSize 29
                // The rule's update and the 27 new skips; the two rows that existed have no entry.
                f.trail.drop(before) shouldHaveSize 28
            }

            test("stops at the rule's end date: no skipped row after it") {
                val f = RecurringFixture.ready()
                val rule = f.dailyRule(daily(endDate = day(2026, 11, 20)))
                f.service.pause(rule.meta.id, STOPPED)

                f.service.resume(rule.meta.id, TODAY)

                f.skippedDates(rule) shouldContainExactly dates(day(2026, 11, 8), day(2026, 11, 20))
            }

            test("stops at the rule's last counted date: no skipped row beyond the count") {
                val f = RecurringFixture.ready()
                val rule = f.dailyRule(daily(start = day(2026, 11, 1), maxCount = 10)) // 1 to 10 Nov
                f.service.pause(rule.meta.id, STOPPED)

                f.service.resume(rule.meta.id, TODAY)

                f.skippedDates(rule) shouldContainExactly dates(day(2026, 11, 8), day(2026, 11, 10))
            }

            test("with no due date inside the pause it only reactivates the rule") {
                val f = RecurringFixture.ready()
                val rule = f.create() // monthly on the 1st
                f.service.pause(rule.meta.id, day(2026, 12, 2))
                val before = f.trail.size

                val resumed = f.service.resume(rule.meta.id, TODAY)

                resumed.status shouldBe RuleStatus.ACTIVE
                f.storedOccurrences().shouldBeEmpty()
                f.trail shouldHaveSize before + 1
            }

            test("pausing and resuming on the same day, or the next, skips nothing") {
                val f = RecurringFixture.ready()
                val rule = f.dailyRule()
                f.service.pause(rule.meta.id, TODAY)
                f.service.resume(rule.meta.id, TODAY)
                f.service.pause(rule.meta.id, STOPPED)
                f.service.resume(rule.meta.id, STOPPED.plusDays(1))

                f.storedOccurrences().shouldBeEmpty()
            }

            test("resuming an active rule is a no-op that writes nothing") {
                val f = RecurringFixture.ready()
                val rule = f.dailyRule()
                val before = f.trail.size

                f.service.resume(rule.meta.id, TODAY) shouldBe rule

                f.trail shouldHaveSize before
                f.storedOccurrences().shouldBeEmpty()
            }

            test("resuming twice leaves the same rows and the same audit entries as resuming once") {
                val f = RecurringFixture.ready()
                val rule = f.dailyRule()
                f.service.pause(rule.meta.id, STOPPED)
                f.service.resume(rule.meta.id, TODAY)
                val rows = f.storedOccurrences()
                val trail = f.trail.size

                f.service.resume(rule.meta.id, TODAY.plusDays(3))

                f.storedOccurrences() shouldBe rows
                f.trail shouldHaveSize trail
            }

            test("a store failure on one skipped date rolls the whole resume back: still paused, nothing written") {
                val f = RecurringFixture.ready()
                val rule = f.dailyRule()
                val paused = f.service.pause(rule.meta.id, STOPPED)
                val failing =
                    RecurringService(
                        f.kit.store,
                        f.kit.writer,
                        RecurringStores(
                            f.ruleRepository,
                            FailingOccurrenceInserts(f.occurrenceRepository, rule.meta.id, day(2026, 12, 1)) {
                                IllegalStateException("boom")
                            },
                        ),
                        f.templateCheck,
                        f.kit.ids,
                    )

                f.shouldRefuse<IllegalStateException> { failing.resume(rule.meta.id, TODAY) }

                f.service.get(rule.meta.id) shouldBe paused
                f.storedOccurrences().shouldBeEmpty()

                // The same call with a working store then does the whole job.
                f.service.resume(rule.meta.id, TODAY)
                f.skippedDates(rule) shouldHaveSize 29
            }
        }
    })
