package dev.imagh.pft.app.ui.goals

import dev.imagh.pft.app.data.QueryWorld
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.runSuspending
import dev.imagh.pft.app.ui.common.HistoryEntry
import dev.imagh.pft.app.ui.common.HistoryNames
import dev.imagh.pft.app.ui.common.HistoryRefs
import dev.imagh.pft.app.ui.common.MomentWords
import dev.imagh.pft.app.ui.transactions.HistoryFixtures
import dev.imagh.pft.app.ui.transactions.HistoryFixtures.akash
import dev.imagh.pft.app.ui.transactions.HistoryFixtures.pixel
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.audit.AuditAction.ARCHIVE
import dev.imagh.pft.ledger.audit.AuditAction.CREATE
import dev.imagh.pft.ledger.audit.AuditAction.DELETE
import dev.imagh.pft.ledger.audit.AuditAction.RESTORE
import dev.imagh.pft.ledger.audit.AuditAction.UNARCHIVE
import dev.imagh.pft.ledger.audit.AuditAction.UPDATE
import dev.imagh.pft.ledger.audit.AuditEntry
import dev.imagh.pft.ledger.goal.GoalDraft
import dev.imagh.pft.ledger.goal.GoalEdit
import dev.imagh.pft.ledger.ids.DeviceId
import dev.imagh.pft.ledger.ids.GoalId
import dev.imagh.pft.ledger.ids.UserId
import dev.imagh.pft.money.Paise
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * [GoalHistoryMapper] (slice G5d, plan GD8): the audit rows of a goal become labelled history. Most cases map
 * hand-built rows with plain English stand-ins for the string resources (the real wording is pinned by
 * `GoalHistoryTextsTest`); the last two write through the real services into an in-memory database, so the columns the
 * mapper reads are the ones `GoalService` writes.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GoalHistoryMapperTest {
    private val database = TestDatabase.create()
    private val kit = RoomTestKit(database)

    @After
    fun closeDatabase() = database.close()

    private val timeFormat = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm").withZone(ZoneOffset.UTC)
    private val dayFormat = DateTimeFormatter.ofPattern("d MMM yyyy")

    private val texts =
        GoalHistoryTexts(
            titles = GoalHistoryTitles("Created", "Edited", "Archived", "Unarchived", "Deleted", "Restored"),
            labels = GoalHistoryLabels("Name", "Target", "Target date", "Already saved"),
            values = GoalHistoryValues("unknown", "none", { dayFormat.format(it) }),
            phrases =
                GoalHistoryPhrases(
                    change = { label, from, to -> "$label $from → $to" },
                    fact = { label, value -> "$label $value" },
                    removed = { "$it removed" },
                ),
            moment =
                MomentWords(
                    date = { timeFormat.format(it) },
                    time = { timeFormat.format(it) },
                    byline = { user, device -> "by $user on $device" },
                ),
        )

    private val t1 = "2026-11-01T06:00:00Z"
    private val t2 = "2026-11-10T06:00:00Z"
    private val t3 = "2026-12-01T06:00:00Z"

    private fun row(
        id: String,
        at: String,
        action: AuditAction,
        vararg changes: Pair<String, Pair<String?, String?>>,
    ): AuditEntry = HistoryFixtures.entry(id, at, "goal" to "g-1", action, *changes)

    private fun edit(vararg changes: Pair<String, Pair<String?, String?>>) = row("e2", t2, UPDATE, *changes)

    private fun map(
        vararg entries: AuditEntry,
        names: HistoryNames = HistoryFixtures.names,
    ): List<HistoryEntry> = GoalHistoryMapper.toHistory(entries.toList(), names, texts)

    // --- Created

    @Test
    fun `a creation lists the target, the date and what was already saved`() {
        val shown =
            map(
                row(
                    "e1",
                    t1,
                    CREATE,
                    "saved_before_tracking" to (null to "4000000"),
                    "target_date" to (null to "2027-03-31"),
                    "name" to (null to "Emergency fund"),
                    "target_amount" to (null to "10000000"),
                ),
            ).single()

        shown.title shouldBe "Created"
        shown.changes shouldBe listOf("Target ₹1,00,000.00", "Target date 31 Mar 2027", "Already saved ₹40,000.00")
        shown.byline shouldBe "by Akash on Pixel"
        shown.time shouldBe "1 Nov 2026, 06:00"
    }

    @Test
    fun `a creation with no date and nothing saved names only the target`() {
        val created =
            row(
                "e1",
                t1,
                CREATE,
                "name" to (null to "Holiday"),
                "target_amount" to (null to "5000000"),
                "saved_before_tracking" to (null to "0"),
            )

        map(created).single().changes shouldBe listOf("Target ₹50,000.00")
    }

    // --- Edited

    @Test
    fun `a new name reads old to new`() {
        val shown = map(edit("name" to ("Emergency fund" to "Rainy day"))).single()

        shown.title shouldBe "Edited"
        shown.changes shouldBe listOf("Name Emergency fund → Rainy day")
    }

    @Test
    fun `a new target reads old to new as money`() {
        map(edit("target_amount" to ("10000000" to "15000000"))).single().changes shouldBe
            listOf("Target ₹1,00,000.00 → ₹1,50,000.00")
    }

    @Test
    fun `a target date moved, added and removed`() {
        map(edit("target_date" to ("2027-03-31" to "2027-06-30"))).single().changes shouldBe
            listOf("Target date 31 Mar 2027 → 30 Jun 2027")
        map(edit("target_date" to (null to "2027-06-30"))).single().changes shouldBe
            listOf("Target date none → 30 Jun 2027")
        map(edit("target_date" to ("2027-03-31" to null))).single().changes shouldBe listOf("Target date removed")
    }

    @Test
    fun `a new already saved amount reads old to new, down to zero too`() {
        map(edit("saved_before_tracking" to ("4000000" to "0"))).single().changes shouldBe
            listOf("Already saved ₹40,000.00 → ₹0.00")
    }

    @Test
    fun `several changes are one entry in a fixed order, whatever order the row holds them`() {
        val shown =
            map(
                edit(
                    "saved_before_tracking" to ("0" to "100"),
                    "target_date" to ("2027-03-31" to null),
                    "target_amount" to ("100" to "200"),
                    "name" to ("A" to "B"),
                ),
            ).single()

        shown.changes shouldBe
            listOf("Name A → B", "Target ₹1.00 → ₹2.00", "Target date removed", "Already saved ₹0.00 → ₹1.00")
    }

    @Test
    fun `a value that does not read is unknown, never the raw text`() {
        val shown =
            map(
                edit(
                    "name" to (null to "Flat"),
                    "target_amount" to ("lots" to "1.5"),
                    "target_date" to ("31/03/2027" to "2027-02-30"),
                    "saved_before_tracking" to ("100" to null),
                ),
            ).single()

        shown.changes shouldBe
            listOf(
                "Name unknown → Flat",
                "Target unknown → unknown",
                "Target date unknown → unknown",
                "Already saved ₹1.00 → unknown",
            )
    }

    @Test
    fun `an unreadable value in a creation is unknown too`() {
        val created =
            row(
                "e1",
                t1,
                CREATE,
                "target_amount" to (null to "x"),
                "target_date" to (null to "soon"),
                "saved_before_tracking" to (null to "y"),
            )

        map(created).single().changes shouldBe
            listOf("Target unknown", "Target date unknown", "Already saved unknown")
    }

    @Test
    fun `an update with nothing the user can see is not an entry`() {
        map(edit()).shouldBeEmpty()
        map(edit("some_other_column" to ("1" to "2"))).shouldBeEmpty()
    }

    // --- Lifecycle

    @Test
    fun `archive, unarchive, delete and restore are titles with no lines`() {
        val snapshot = "target_amount" to ("100" to "100")
        val shown =
            map(
                row("e1", "2026-11-01T06:00:00Z", ARCHIVE, "archived_at" to (null to t1)),
                row("e2", "2026-11-02T06:00:00Z", UNARCHIVE, "archived_at" to (t1 to null)),
                row("e3", "2026-11-03T06:00:00Z", DELETE, snapshot),
                row("e4", "2026-11-04T06:00:00Z", RESTORE, snapshot),
            )

        shown.map { it.title } shouldBe listOf("Restored", "Deleted", "Unarchived", "Archived")
        shown.flatMap { it.changes }.shouldBeEmpty()
    }

    // --- Order, scope and names

    @Test
    fun `entries are newest first, a time tie broken by the entry id, whatever order they are handed in`() {
        val shown =
            map(
                row("b", t2, ARCHIVE),
                row("c", t3, DELETE),
                row("a", t2, UNARCHIVE),
                row("z", t1, RESTORE),
            )

        shown.map { it.title } shouldBe listOf("Deleted", "Archived", "Unarchived", "Restored")
    }

    @Test
    fun `a row about another kind of record is not shown`() {
        val other = HistoryFixtures.entry("e1", t1, "category" to "g-1", UPDATE, "name" to ("A" to "B"))

        map(other).shouldBeEmpty()
        map().shouldBeEmpty()
    }

    @Test
    fun `a user or device with no name reads as unknown, never an id`() {
        val nameless = HistoryNames(emptyMap(), emptyMap(), emptyMap(), emptyMap(), emptyMap())

        map(row("e1", t1, DELETE), names = nameless).single().byline shouldBe "by unknown on unknown"
    }

    @Test
    fun `only the users and devices are looked up`() {
        val tablet = DeviceId("tablet")
        val priya = UserId("priya")
        val other = row("e2", t2, DELETE).copy(userId = priya, deviceId = tablet)

        GoalHistoryMapper.referencedIds(listOf(row("e1", t1, CREATE, "name" to (null to "A")), other)) shouldBe
            HistoryRefs(emptySet(), emptySet(), emptySet(), setOf(akash, priya), setOf(pixel, tablet))
    }

    // --- Over the real services

    private suspend fun history(id: GoalId): List<HistoryEntry> {
        val entries = kit.auditQueries.forGoal(id)
        val me = kit.identity.requireIdentity()
        val names =
            HistoryNames(
                emptyMap(),
                emptyMap(),
                emptyMap(),
                mapOf(me.user.id to "Akash"),
                mapOf(me.device.id to "Pixel"),
            )
        return GoalHistoryMapper.toHistory(entries, names, texts)
    }

    @Test
    fun `every change the goal service writes reads from its own columns`() =
        runSuspending {
            kit.initialise()

            suspend fun later() = kit.clock.advance(Duration.ofMinutes(1))
            val date = LocalDate.of(2027, 3, 31)
            val id =
                kit.goals
                    .create(GoalDraft("Emergency fund", Paise(1_00_000_00), date, Paise(40_000_00)))
                    .meta.id
            later()
            kit.goals.edit(id, GoalEdit("Rainy day", Paise(1_50_000_00), null, Paise(45_000_00)))
            later()
            kit.goals.archive(id)
            later()
            kit.goals.unarchive(id)
            later()
            kit.goals.delete(id)
            later()
            kit.goals.restore(id)

            history(id).map { it.title to it.changes } shouldBe
                listOf(
                    "Restored" to emptyList(),
                    "Deleted" to emptyList(),
                    "Unarchived" to emptyList(),
                    "Archived" to emptyList(),
                    "Edited" to
                        listOf(
                            "Name Emergency fund → Rainy day",
                            "Target ₹1,00,000.00 → ₹1,50,000.00",
                            "Target date removed",
                            "Already saved ₹40,000.00 → ₹45,000.00",
                        ),
                    "Created" to
                        listOf("Target ₹1,00,000.00", "Target date 31 Mar 2027", "Already saved ₹40,000.00"),
                )
        }

    @Test
    fun `adding and removing a contribution writes no goal row, so the history is unchanged`() =
        runSuspending {
            val world = QueryWorld(kit).start()
            val id =
                kit.goals
                    .create(GoalDraft("Emergency fund", Paise(1_00_000_00)))
                    .meta.id
            val expense = world.spend(QueryWorld.ist(2026, 11, 5), world.item(1_000_00))
            val spent = expense.transaction.meta.id
            val before = history(id)
            before.map { it.title } shouldBe listOf("Created")

            kit.goalLinks.link(spent, id)

            history(id) shouldBe before
            // The link was really made, and is in the transaction's own history.
            kit.auditQueries.forTransaction(spent).count { "goal_id" in it.changes } shouldBe 1

            kit.goalLinks.unlink(spent)

            history(id) shouldBe before
            kit.auditQueries.forTransaction(spent).count { "goal_id" in it.changes } shouldBe 2
        }
}
