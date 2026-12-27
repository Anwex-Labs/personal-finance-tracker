package dev.imagh.pft.ledger.goal

import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.audit.FieldChange
import dev.imagh.pft.ledger.ids.GoalId
import dev.imagh.pft.ledger.matchers.shouldHaveAudited
import dev.imagh.pft.ledger.tx.TransactionRunner
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.money.Paise
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import java.time.Duration

/** The goal's lifecycle: what is stored, what is audited and what is refused (plan GD3). */
class GoalServiceTest :
    FunSpec({
        context("create") {
            test("stores the goal as one audited CREATE, attributed to who and where") {
                val f = GoalFixture()
                val me = f.kit.initialise()

                val goal =
                    f.service.create(
                        aGoalDraft(
                            name = "  Emergency fund ",
                            targetAmount = Paise(1_00_000_00),
                            targetDate = date(2027, 3, 31),
                            savedBeforeTracking = Paise(40_000_00),
                        ),
                    )

                f.stored() shouldBe listOf(goal)
                goal.name shouldBe "Emergency fund"
                goal.meta.isActive shouldBe true
                goal.meta.createdByUserId shouldBe me.user.id
                goal.meta.createdOnDeviceId shouldBe me.device.id
                f.goalTrail() shouldHaveSize 1
                f.trail.shouldHaveAudited(
                    "goal",
                    goal.meta.id.value,
                    AuditAction.CREATE,
                    changes =
                        mapOf(
                            "name" to FieldChange(null, "Emergency fund"),
                            "target_amount" to FieldChange(null, "10000000"),
                            "target_date" to FieldChange(null, "2027-03-31"),
                            "saved_before_tracking" to FieldChange(null, "4000000"),
                        ),
                    userId = me.user.id,
                    deviceId = me.device.id,
                )
            }

            test("a name another goal has, ignoring case and spaces, is DuplicateName(goal)") {
                val f = GoalFixture().start()
                f.created("Holiday")

                f
                    .shouldRefuse<LedgerError.DuplicateName> { f.service.create(aGoalDraft(name = " HOLIDAY ")) }
                    .what shouldBe "goal"
            }

            test("an archived goal still holds its name") {
                val f = GoalFixture().start()
                f.service.archive(f.created("Holiday").meta.id)

                f.shouldRefuse<LedgerError.DuplicateName> { f.service.create(aGoalDraft(name = "holiday")) }
            }

            test("a deleted goal frees its name") {
                val f = GoalFixture().start()
                f.service.delete(f.created("Holiday").meta.id)

                f.created("Holiday").name shouldBe "Holiday"
            }

            test("a draft that is not valid writes nothing") {
                val f = GoalFixture().start()

                f.shouldRefuse<LedgerError.AmountNotPositive> {
                    f.service.create(aGoalDraft(targetAmount = Paise.ZERO))
                }
            }

            test("before first-run setup it is refused and nothing is written") {
                val f = GoalFixture()

                f.shouldRefuse<LedgerError.NotInitialised> { f.service.create(aGoalDraft()) }
            }
        }

        context("edit") {
            fun editOf(goal: Goal) = GoalEdit(goal.name, goal.targetAmount, goal.targetDate, goal.savedBeforeTracking)

            test("audits one UPDATE with only the fields that changed") {
                val f = GoalFixture().start()
                val goal = f.created()
                f.kit.clock.advance(Duration.ofMinutes(1))

                val edited =
                    f.service.edit(
                        goal.meta.id,
                        editOf(goal).copy(targetAmount = Paise(1_50_000_00), targetDate = date(2027, 3, 31)),
                    )

                f.stored() shouldBe listOf(edited)
                edited.targetAmount shouldBe Paise(1_50_000_00)
                f.goalTrail() shouldHaveSize 2
                f.trail.shouldHaveAudited(
                    "goal",
                    goal.meta.id.value,
                    AuditAction.UPDATE,
                    changes =
                        mapOf(
                            "target_amount" to FieldChange("10000000", "15000000"),
                            "target_date" to FieldChange(null, "2027-03-31"),
                        ),
                )
            }

            test("every part can be changed, and a date can be removed") {
                val f = GoalFixture().start()
                val goal = f.service.create(aGoalDraft(targetDate = date(2027, 3, 31)))

                val edited = f.service.edit(goal.meta.id, GoalEdit(" Car ", Paise(500), null, Paise(900)))

                edited.name shouldBe "Car"
                edited.targetAmount shouldBe Paise(500)
                edited.targetDate shouldBe null
                edited.savedBeforeTracking shouldBe Paise(900)
                f.stored() shouldBe listOf(edited)
            }

            test("an edit that changes nothing writes nothing") {
                val f = GoalFixture().start()
                val goal = f.created()
                val entries = f.trail.toList()
                f.kit.clock.advance(Duration.ofMinutes(1))

                f.service.edit(goal.meta.id, editOf(goal).copy(name = "  Emergency fund ")) shouldBe goal

                f.stored() shouldBe listOf(goal)
                f.trail.toList() shouldBe entries
            }

            test("renaming a goal to its own name in another case is allowed") {
                val f = GoalFixture().start()
                val goal = f.created("Holiday")

                f.service.edit(goal.meta.id, editOf(goal).copy(name = "HOLIDAY")).name shouldBe "HOLIDAY"
            }

            test("taking another goal's name is refused, even an archived one's") {
                val f = GoalFixture().start()
                f.service.archive(f.created("Car").meta.id)
                val goal = f.created("Holiday")

                f.shouldRefuse<LedgerError.DuplicateName> {
                    f.service.edit(goal.meta.id, editOf(goal).copy(name = " car "))
                }
            }

            test("values that are not valid write nothing") {
                val f = GoalFixture().start()
                val goal = f.created()

                f.shouldRefuse<LedgerError.InvalidRange> {
                    f.service.edit(goal.meta.id, editOf(goal).copy(savedBeforeTracking = Paise(-1)))
                }
            }

            test("an archived goal can be edited and stays archived") {
                val f = GoalFixture().start()
                val goal = f.service.archive(f.created().meta.id)

                val edited = f.service.edit(goal.meta.id, editOf(goal).copy(name = "Rainy day"))

                edited.meta.isArchived shouldBe true
            }

            test("an unknown goal is NotFound and a deleted one Deleted") {
                val f = GoalFixture().start()
                val goal = f.created()
                f.service.delete(goal.meta.id)

                f.shouldRefuse<LedgerError.NotFound> { f.service.edit(GoalId("nope"), editOf(goal)) }
                f.shouldRefuse<LedgerError.Deleted> { f.service.edit(goal.meta.id, editOf(goal)) }
            }

            test("a missing goal is reported before the new values are judged") {
                val f = GoalFixture().start()
                val goal = f.created()
                f.service.delete(goal.meta.id)
                val blank = editOf(goal).copy(name = " ")

                f.shouldRefuse<LedgerError.NotFound> { f.service.edit(GoalId("nope"), blank) }
                f.shouldRefuse<LedgerError.Deleted> { f.service.edit(goal.meta.id, blank) }
            }
        }

        context("archive and unarchive") {
            test("audit archived_at, and doing either again writes nothing") {
                val f = GoalFixture().start()
                val goal = f.created()
                f.kit.clock.advance(Duration.ofMinutes(1))
                val at = f.kit.clock.instant()

                val archived = f.service.archive(goal.meta.id)

                archived.meta.archivedAt shouldBe at
                f.stored() shouldBe listOf(archived)
                f.trail.shouldHaveAudited(
                    "goal",
                    goal.meta.id.value,
                    AuditAction.ARCHIVE,
                    changes = mapOf("archived_at" to FieldChange(null, at.toString())),
                )
                val entries = f.trail.toList()
                f.service.archive(goal.meta.id) shouldBe archived
                f.trail.toList() shouldBe entries

                val active = f.service.unarchive(goal.meta.id)

                active.meta.isActive shouldBe true
                f.trail.shouldHaveAudited(
                    "goal",
                    goal.meta.id.value,
                    AuditAction.UNARCHIVE,
                    changes = mapOf("archived_at" to FieldChange(at.toString(), null)),
                )
                val after = f.trail.toList()
                f.service.unarchive(goal.meta.id) shouldBe active
                f.trail.toList() shouldBe after
            }

            test("an unknown goal is NotFound and a deleted one Deleted") {
                val f = GoalFixture().start()
                val goal = f.created()
                f.service.delete(goal.meta.id)

                f.shouldRefuse<LedgerError.NotFound> { f.service.archive(GoalId("nope")) }
                f.shouldRefuse<LedgerError.Deleted> { f.service.archive(goal.meta.id) }
                f.shouldRefuse<LedgerError.NotFound> { f.service.unarchive(GoalId("nope")) }
                f.shouldRefuse<LedgerError.Deleted> { f.service.unarchive(goal.meta.id) }
            }
        }

        context("delete and restore") {
            test("are audited tombstones, and doing either again writes nothing") {
                val f = GoalFixture().start()
                val goal = f.created()

                val deleted = f.service.delete(goal.meta.id)

                deleted.meta.isDeleted shouldBe true
                f.stored() shouldBe listOf(deleted)
                f.trail.shouldHaveAudited("goal", goal.meta.id.value, AuditAction.DELETE)
                val entries = f.trail.toList()
                f.service.delete(goal.meta.id) shouldBe deleted
                f.trail.toList() shouldBe entries

                val restored = f.service.restore(goal.meta.id)

                restored.meta.isDeleted shouldBe false
                f.stored() shouldBe listOf(restored)
                f.trail.shouldHaveAudited("goal", goal.meta.id.value, AuditAction.RESTORE)
                val after = f.trail.toList()
                f.service.restore(goal.meta.id) shouldBe restored
                f.trail.toList() shouldBe after
            }

            test("an archived goal comes back archived") {
                val f = GoalFixture().start()
                val id =
                    f.service
                        .archive(f.created().meta.id)
                        .meta.id
                f.service.delete(id)

                f.service
                    .restore(id)
                    .meta.isArchived shouldBe true
            }

            test("restore is refused while another goal has the name") {
                val f = GoalFixture().start()
                val old = f.created("Holiday")
                f.service.delete(old.meta.id)
                f.created("holiday")

                f
                    .shouldRefuse<LedgerError.DuplicateName> { f.service.restore(old.meta.id) }
                    .what shouldBe "goal"
            }

            test("an unknown goal is NotFound") {
                val f = GoalFixture().start()

                f.shouldRefuse<LedgerError.NotFound> { f.service.delete(GoalId("nope")) }
                f.shouldRefuse<LedgerError.NotFound> { f.service.restore(GoalId("nope")) }
            }
        }

        context("get") {
            test("returns a live or archived goal, and null for a deleted or unknown one") {
                val f = GoalFixture().start()
                val goal = f.created()
                f.service.get(goal.meta.id) shouldBe goal

                val archived = f.service.archive(goal.meta.id)
                f.service.get(goal.meta.id) shouldBe archived

                f.service.delete(goal.meta.id)
                f.service.get(goal.meta.id) shouldBe null
                f.service.get(GoalId("nope")) shouldBe null
            }
        }

        context("the name check and the write it guards") {
            test("run in one transaction for create, edit and restore") {
                val f = GoalFixture().start()
                val scope = ScopeRecorder(f.kit.store)
                val watched = WatchedGoals(f.kit.goalRepository, scope)
                val service = GoalService(scope, f.kit.writer, watched, f.kit.ids)

                val goal = service.create(aGoalDraft())
                watched.calls shouldBe listOf("read" to true, "write" to true)

                watched.calls.clear()
                service.edit(goal.meta.id, GoalEdit("Car", goal.targetAmount, null, Paise.ZERO))
                watched.calls shouldBe listOf("read" to true, "write" to true)

                service.delete(goal.meta.id)
                watched.calls.clear()
                service.restore(goal.meta.id)
                watched.calls shouldBe listOf("read" to true, "write" to true)
            }
        }
    })

/** The kit's runner, noting whether a call is inside a transaction the **service** opened. */
internal class ScopeRecorder(
    private val real: TransactionRunner,
) : TransactionRunner {
    var depth = 0
        private set

    override suspend fun <T> inTransaction(block: suspend () -> T): T =
        real.inTransaction {
            depth++
            try {
                block()
            } finally {
                depth--
            }
        }
}

/** The goal store, logging each name read and each write with whether the service's transaction was open. */
private class WatchedGoals(
    private val real: GoalRepository,
    private val scope: ScopeRecorder,
) : GoalRepository by real {
    val calls = mutableListOf<Pair<String, Boolean>>()

    override suspend fun allLive(): List<Goal> = real.allLive().also { calls += "read" to (scope.depth > 0) }

    override suspend fun insert(entity: Goal) {
        calls += "write" to (scope.depth > 0)
        real.insert(entity)
    }

    override suspend fun update(entity: Goal) {
        calls += "write" to (scope.depth > 0)
        real.update(entity)
    }
}
