package dev.imagh.pft.app.ui.recurring

import dev.imagh.pft.app.ui.common.HistoryEntry
import dev.imagh.pft.app.ui.common.HistoryNames
import dev.imagh.pft.app.ui.recurring.RecurringHistoryFixtures.created
import dev.imagh.pft.app.ui.recurring.RecurringHistoryFixtures.edited
import dev.imagh.pft.app.ui.recurring.RecurringHistoryFixtures.names
import dev.imagh.pft.app.ui.recurring.RecurringHistoryFixtures.occurrence
import dev.imagh.pft.app.ui.recurring.RecurringHistoryFixtures.occurrenceCreated
import dev.imagh.pft.app.ui.recurring.RecurringHistoryFixtures.rule
import dev.imagh.pft.app.ui.recurring.RecurringHistoryFixtures.status
import dev.imagh.pft.app.ui.recurring.RecurringHistoryFixtures.texts
import dev.imagh.pft.app.ui.transactions.HistoryFixtures
import dev.imagh.pft.app.ui.transactions.HistoryFixtures.akash
import dev.imagh.pft.app.ui.transactions.HistoryFixtures.pixel
import dev.imagh.pft.ledger.audit.AuditAction.CREATE
import dev.imagh.pft.ledger.audit.AuditAction.DELETE
import dev.imagh.pft.ledger.audit.AuditAction.RESTORE
import dev.imagh.pft.ledger.audit.AuditAction.UPDATE
import dev.imagh.pft.ledger.audit.AuditEntry
import dev.imagh.pft.ledger.audit.AuditSource
import dev.imagh.pft.ledger.ids.DeviceId
import dev.imagh.pft.ledger.ids.UserId
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import org.junit.Test
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * [RecurringHistoryMapper] (slice E E4e, plan ED18): the audit rows of a recurring rule and its occurrences become
 * labelled history. Pure, so no resources and no database: the words come from [RecurringHistoryFixtures.texts], the
 * names from [RecurringHistoryFixtures.names].
 */
class RecurringHistoryMapperTest {
    private fun map(
        vararg entries: AuditEntry,
        names: HistoryNames = RecurringHistoryFixtures.names,
        zone: ZoneId = ZoneOffset.UTC,
    ): List<HistoryEntry> = RecurringHistoryMapper.toHistory(entries.toList(), names, texts, zone)

    private val t1 = "2026-10-01T06:00:00Z"
    private val t2 = "2026-11-03T06:00:00Z"
    private val t3 = "2026-12-01T06:00:00Z"

    // --- The rule

    @Test
    fun `a creation lists what the rule was created with, tags sorted by name`() {
        val shown = map(created()).single()

        shown.title shouldBe "Created"
        shown.changes shouldBe
            listOf("Name Netflix", "Amount ₹649.00", "Account HDFC", "Category Groceries", "Tags Gift, Trip")
        shown.byline shouldBe "by Akash on Pixel"
    }

    @Test
    fun `a creation of a transfer names both accounts`() {
        val shown =
            map(
                rule(
                    "e1",
                    t1,
                    CREATE,
                    "name" to (null to "Save"),
                    "amount" to (null to "100000"),
                    "account_id" to (null to "a-hdfc"),
                    "to_account_id" to (null to "a-sbi"),
                ),
            ).single()

        shown.changes shouldBe listOf("Name Save", "Amount ₹1,000.00", "Account HDFC", "To SBI")
    }

    @Test
    fun `an amount change reads old and new`() {
        val shown = map(edited("e2", t2, "amount" to ("64900" to "69900"))).single()

        shown.title shouldBe "Edited"
        shown.changes shouldBe listOf("Amount ₹649.00 → ₹699.00")
    }

    @Test
    fun `an edit lists its lines in a fixed order whatever order the row holds them`() {
        val shown =
            map(
                edited(
                    "e2",
                    t2,
                    "mode" to ("CONFIRM" to "AUTO"),
                    "tag_ids" to ("g-trip" to "g-gift,g-trip"),
                    "category_id" to ("c-groc" to "c-stat"),
                    "to_account_id" to (null to "a-sbi"),
                    "account_id" to ("a-hdfc" to "a-sbi"),
                    "amount" to ("64900" to "69900"),
                    "name" to ("Netflix" to "Netflix HD"),
                ),
            ).single()

        shown.changes shouldBe
            listOf(
                "Name Netflix → Netflix HD",
                "Amount ₹649.00 → ₹699.00",
                "Account HDFC → SBI",
                "To none → SBI",
                "Category Groceries → Stationery",
                "Tags Trip → Gift, Trip",
                "When due confirm → auto",
            )
    }

    @Test
    fun `an end date and a count read as a date and a number, none when removed`() {
        val shown =
            map(
                edited("e2", t2, "end_date" to (null to "2027-03-01"), "max_count" to ("12" to null)),
            ).single()

        shown.changes shouldBe listOf("Ends on none → 1 Mar 2027", "Dates 12 → none")
    }

    @Test
    fun `a count of zero or less is not a count`() {
        val shown = map(edited("e2", t2, "max_count" to ("0" to "-3"))).single()

        shown.changes shouldBe listOf("Dates unknown → unknown")
    }

    @Test
    fun `tags are listed by name ignoring case, whatever order their ids were stored, one with no name last`() {
        val shown =
            map(edited("e2", t2, "tag_ids" to (null to "g-trip,g-gift,g-cash"), "category_id" to (null to "c-groc")))
                .single()
        val withUnnamed = map(edited("e3", t3, "tag_ids" to (null to "g-gone,g-trip,g-cash"))).single()

        shown.changes shouldBe listOf("Category none → Groceries", "Tags none → cash, Gift, Trip")
        withUnnamed.changes shouldBe listOf("Tags none → cash, Trip, unknown")
    }

    @Test
    fun `an update with nothing the user can see is not an entry`() {
        map(edited("e2", t2, "status_since" to (null to "2026-11-03"))) shouldBe emptyList()
    }

    @Test
    fun `pausing, cancelling and resuming each have their own title and no change lines`() {
        val shown =
            map(
                status("e2", t1, "ACTIVE", "PAUSED"),
                status("e3", t2, "PAUSED", "CANCELLED"),
                status("e4", t3, "CANCELLED", "ACTIVE"),
            )

        shown.map { it.title } shouldContainExactly listOf("Resumed", "Cancelled", "Paused")
        shown.all { it.changes.isEmpty() } shouldBe true
    }

    @Test
    fun `deleting and restoring a rule are entries with their own titles`() {
        val shown = map(rule("e2", t2, DELETE), rule("e3", t3, RESTORE))

        shown.map { it.title } shouldContainExactly listOf("Restored", "Deleted")
    }

    // --- The dates

    @Test
    fun `a date added by the engine reads added automatically, one the user confirmed reads you confirmed`() {
        val shown =
            map(
                occurrenceCreated("e2", t3, "2026-12-01", "CREATED", "o-dec", AuditSource.RECURRING),
                occurrenceCreated("e3", t2, "2026-11-01", "CREATED", "o-nov", AuditSource.MANUAL),
            )

        shown.map { it.title } shouldContainExactly listOf("1 Dec: added automatically", "1 Nov: you confirmed")
        shown.all { it.changes.isEmpty() } shouldBe true
        shown.first().byline shouldBe "by Akash on Pixel"
    }

    @Test
    fun `a skipped date reads skipped and a waiting one reads waiting for you`() {
        val shown =
            map(
                occurrenceCreated("e2", t1, "2026-10-01", "SKIPPED", "o-oct"),
                occurrenceCreated("e3", t2, "2026-11-01", "PENDING", "o-nov", AuditSource.RECURRING),
            )

        shown.map { it.title } shouldContainExactly listOf("1 Nov: waiting for you", "1 Oct: skipped")
    }

    @Test
    fun `a waiting date that is then confirmed or skipped keeps its date from the row that created it`() {
        val shown =
            map(
                occurrenceCreated("e2", t1, "2026-10-01", "PENDING", "o-oct", AuditSource.RECURRING),
                occurrence(
                    "e3",
                    t2,
                    UPDATE,
                    "state" to ("PENDING" to "CREATED"),
                    "transaction_id" to (null to "t-9"),
                    occurrence = "o-oct",
                ),
                occurrenceCreated("e4", t2, "2026-11-01", "PENDING", "o-nov", AuditSource.RECURRING),
                occurrence("e5", t3, UPDATE, "state" to ("PENDING" to "SKIPPED"), occurrence = "o-nov"),
            )

        shown.map { it.title } shouldContainExactly
            listOf("1 Nov: skipped", "1 Nov: waiting for you", "1 Oct: you confirmed", "1 Oct: waiting for you")
    }

    @Test
    fun `a waiting date the engine then adds by itself reads added automatically`() {
        val shown =
            map(
                occurrenceCreated("e2", t1, "2026-10-01", "PENDING", "o-oct", AuditSource.RECURRING),
                occurrence(
                    "e3",
                    t2,
                    UPDATE,
                    "state" to ("PENDING" to "CREATED"),
                    "transaction_id" to (null to "t-9"),
                    occurrence = "o-oct",
                    source = AuditSource.RECURRING,
                ),
            )

        shown.first().title shouldBe "1 Oct: added automatically"
    }

    // --- Resume folds the dates it skipped

    private val resumed = status("r1", "2026-12-01T06:00:00Z", "PAUSED", "ACTIVE")

    private fun skip(
        id: String,
        at: String,
        due: String,
        user: UserId = akash,
        device: DeviceId = pixel,
    ) = occurrenceCreated(id, at, due, "SKIPPED", "o-$due", user = user, device = device)

    @Test
    fun `the dates a resume skipped fold into it`() {
        val shown =
            map(
                resumed,
                skip("s1", "2026-12-01T06:00:00Z", "2026-11-05"),
                skip("s2", "2026-12-01T06:00:01Z", "2026-11-06"),
            )

        shown.map { it.title } shouldContainExactly listOf("Resumed · 2 dates skipped")
        shown.single().byline shouldBe "by Akash on Pixel"
    }

    @Test
    fun `a single skipped date reads as one date`() {
        map(resumed, skip("s1", "2026-12-01T06:00:00Z", "2026-11-05")).map { it.title } shouldContainExactly
            listOf("Resumed · 1 date skipped")
    }

    @Test
    fun `a skip the user makes later is its own entry, not part of the resume`() {
        val shown =
            map(
                resumed,
                skip("s1", "2026-12-01T06:00:01Z", "2026-11-05"),
                skip("s2", "2026-12-01T06:05:00Z", "2026-12-08"),
            )

        shown.map { it.title } shouldContainExactly listOf("8 Dec: skipped", "Resumed · 1 date skipped")
    }

    @Test
    fun `a skip written by someone else is not folded`() =
        staysApart(skip("s1", "2026-12-01T06:00:00Z", "2026-11-05", user = UserId("u-other")), "5 Nov: skipped")

    @Test
    fun `a skip written on another device is not folded`() =
        staysApart(skip("s1", "2026-12-01T06:00:00Z", "2026-11-05", device = DeviceId("d-other")), "5 Nov: skipped")

    @Test
    fun `a row of another kind with a skipped state right after a resume is neither folded nor shown`() {
        val other =
            HistoryFixtures.entry(
                "s1",
                "2026-12-01T06:00:00Z",
                "category" to "c-1",
                CREATE,
                "state" to (null to "SKIPPED"),
            )

        map(resumed, other).map { it.title } shouldContainExactly listOf("Resumed")
    }

    @Test
    fun `a skip that follows another entry is not folded, and a skip with no resume stands alone`() {
        val between = edited("r2", "2026-12-01T06:00:00Z", "name" to ("A" to "B"))
        val shown =
            map(
                resumed,
                between,
                skip("s1", "2026-12-01T06:00:01Z", "2026-11-05"),
                skip("s0", "2026-10-02T06:00:00Z", "2026-10-01"),
            )

        shown.map { it.title } shouldContainExactly
            listOf("5 Nov: skipped", "Edited", "Resumed", "1 Oct: skipped")
    }

    /** [row], written right after the resume, must stay its own entry and leave the resume unfolded. */
    private fun staysApart(
        row: AuditEntry,
        title: String,
    ) {
        map(resumed, row).map { it.title } shouldContainExactlyInAnyOrder listOf("Resumed", title)
    }

    @Test
    fun `a date the user confirmed right after a resume is not folded into it`() =
        staysApart(
            occurrenceCreated("s1", "2026-12-01T06:00:00Z", "2026-11-05", "CREATED", "o-a"),
            "5 Nov: you confirmed",
        )

    @Test
    fun `a waiting date right after a resume is not folded into it`() =
        staysApart(
            occurrenceCreated("s1", "2026-12-01T06:00:00Z", "2026-11-05", "PENDING", "o-a"),
            "5 Nov: waiting for you",
        )

    @Test
    fun `a skip the engine wrote right after a resume is not folded into it`() =
        staysApart(
            occurrenceCreated("s1", "2026-12-01T06:00:00Z", "2026-11-05", "SKIPPED", "o-a", AuditSource.RECURRING),
            "5 Nov: skipped",
        )

    @Test
    fun `skipping a waiting date right after a resume is an update, not folded into it`() {
        val waiting = occurrenceCreated("w1", t1, "2026-11-05", "PENDING", "o-a", AuditSource.RECURRING)
        val skipped =
            occurrence("s1", "2026-12-01T06:00:00Z", UPDATE, "state" to ("PENDING" to "SKIPPED"), occurrence = "o-a")

        map(waiting, resumed, skipped).map { it.title } shouldContainExactly
            listOf("5 Nov: skipped", "Resumed", "5 Nov: waiting for you")
    }

    // The resume skips only due dates strictly after the day the rule stopped and strictly before the day it
    // resumed (RecurringService.resume), so a skip outside that gap is the user's own, whatever the time.

    /** A resume at [at] of a rule stopped on [since]. */
    private fun resumeOf(
        at: String,
        since: String?,
    ) = status("r1", at, "PAUSED", "ACTIVE", since = since)

    @Test
    fun `a skip exactly at the end of the window folds, one millisecond later does not`() {
        map(resumed, skip("s1", "2026-12-01T06:00:05Z", "2026-11-05")).map { it.title } shouldContainExactly
            listOf("Resumed · 1 date skipped")
        staysApart(skip("s1", "2026-12-01T06:00:05.001Z", "2026-11-05"), "5 Nov: skipped")
    }

    @Test
    fun `a rule's own creation is never a resume, though it also becomes active`() {
        // The service never writes a stop day on a creation; it is added here so the action check alone decides.
        val creation =
            rule(
                "e1",
                "2026-12-01T06:00:00Z",
                CREATE,
                "status" to (null to "ACTIVE"),
                "status_since" to ("2026-11-03" to null),
            )

        map(creation, skip("s1", "2026-12-01T06:00:01Z", "2026-11-05")).map { it.title } shouldContainExactly
            listOf("5 Nov: skipped", "Created")
    }

    @Test
    fun `a zero-gap resume followed at once by a skip of the next date does not fold it`() {
        val shown =
            map(
                resumeOf("2026-12-01T06:00:00Z", since = "2026-11-30"),
                skip("s1", "2026-12-01T06:00:00.500Z", "2026-12-01"),
            )

        shown.map { it.title } shouldContainExactly listOf("1 Dec: skipped", "Resumed")
    }

    @Test
    fun `a skip of the day the rule stopped or earlier is not folded`() {
        val stopDay = skip("s1", "2026-12-01T06:00:00Z", "2026-11-03")
        val before = skip("s2", "2026-12-01T06:00:00Z", "2026-11-02")

        map(resumed, stopDay).map { it.title } shouldContainExactlyInAnyOrder listOf("Resumed", "3 Nov: skipped")
        map(resumed, before).map { it.title } shouldContainExactlyInAnyOrder listOf("Resumed", "2 Nov: skipped")
    }

    @Test
    fun `a skip of the day of the resume or later is not folded`() {
        val resumeDay = skip("s1", "2026-12-01T06:00:00Z", "2026-12-01")
        val later = skip("s2", "2026-12-01T06:00:00Z", "2026-12-15")

        map(resumed, resumeDay).map { it.title } shouldContainExactlyInAnyOrder listOf("Resumed", "1 Dec: skipped")
        map(resumed, later).map { it.title } shouldContainExactlyInAnyOrder listOf("Resumed", "15 Dec: skipped")
    }

    @Test
    fun `the resume day is read in the zone it was made in`() {
        // 20:00 UTC is already 2 Dec at +05:30, so 1 Dec lies before the resume there and is its skipped date.
        val late = resumeOf("2026-12-01T20:00:00Z", since = "2026-11-03")
        val onDay = skip("s1", "2026-12-01T20:00:00Z", "2026-12-01")

        map(late, onDay, zone = ZoneOffset.ofHoursMinutes(5, 30)).map { it.title } shouldContainExactly
            listOf("Resumed · 1 date skipped")
        map(late, onDay, zone = ZoneOffset.UTC).map { it.title } shouldContainExactlyInAnyOrder
            listOf("Resumed", "1 Dec: skipped")
    }

    @Test
    fun `a resume row that lost its stop day folds nothing`() {
        val noStopDay = resumeOf("2026-12-01T06:00:00Z", since = null)
        val shown = map(noStopDay, skip("s1", "2026-12-01T06:00:00Z", "2026-11-05"))

        shown.map { it.title } shouldContainExactly listOf("5 Nov: skipped", "Resumed")
    }

    @Test
    fun `a folded date is still remembered, so a later change to it names its day`() {
        val confirmed =
            occurrence(
                "c1",
                "2026-12-02T06:00:00Z",
                UPDATE,
                "state" to ("SKIPPED" to "CREATED"),
                occurrence = "o-2026-11-05",
            )

        val shown = map(resumed, skip("s1", "2026-12-01T06:00:00Z", "2026-11-05"), confirmed)

        shown.map { it.title } shouldContainExactly listOf("5 Nov: you confirmed", "Resumed · 1 date skipped")
    }

    @Test
    fun `a pause or cancel is never folded with skips after it`() {
        val shown =
            map(
                status("p1", "2026-12-01T06:00:00Z", "ACTIVE", "PAUSED"),
                skip("s1", "2026-12-01T06:00:00Z", "2026-11-05"),
            )

        shown.map { it.title } shouldContainExactly listOf("5 Nov: skipped", "Paused")
    }

    // --- Order

    @Test
    fun `entries are newest first whatever order the rows are handed in, a time tie broken by entry id`() {
        val a = edited("e-a", t2, "name" to ("A" to "B"))
        val b = edited("e-b", t2, "name" to ("B" to "C"))
        val c = created("e0", t1)

        val forward = map(c, a, b).map { it.changes }
        val backward = map(b, a, c).map { it.changes }

        forward shouldBe backward
        forward.first() shouldBe listOf("Name B → C")
    }

    // --- Unreadable values read as unknown, never raw

    @Test
    fun `an unreadable amount, an unknown account or category and an unreadable mode read as unknown`() {
        val shown =
            map(
                edited(
                    "e2",
                    t2,
                    "amount" to ("64900" to "12x"),
                    "account_id" to ("a-gone" to "a-sbi"),
                    "category_id" to ("c-groc" to "c-gone"),
                    "mode" to ("CONFIRM" to "SOMETIMES"),
                    "tag_ids" to ("g-trip" to "g-gone"),
                    "end_date" to (null to "next week"),
                    "max_count" to (null to "many"),
                ),
            ).single()

        shown.changes shouldBe
            listOf(
                "Amount ₹649.00 → unknown",
                "Account unknown → SBI",
                "Category Groceries → unknown",
                "Tags Trip → unknown",
                "Ends on none → unknown",
                "Dates none → unknown",
                "When due confirm → unknown",
            )
    }

    @Test
    fun `an unreadable creation never shows the raw value`() {
        val shown =
            map(
                rule(
                    "e1",
                    t1,
                    CREATE,
                    "name" to (null to "Netflix"),
                    "amount" to (null to "-"),
                    "account_id" to (null to "a-gone"),
                ),
            ).single()

        shown.changes shouldBe listOf("Name Netflix", "Amount unknown", "Account unknown")
    }

    @Test
    fun `a status that is not one of the three reads as unknown`() {
        val shown = map(status("e2", t2, "ACTIVE", "ON_HOLD")).single()

        shown.title shouldBe "Edited"
        shown.changes shouldBe listOf("Status unknown")
    }

    @Test
    fun `a date whose row never arrived, or whose date or state is unreadable, reads as unknown`() {
        val shown =
            map(
                occurrence("e1", t1, UPDATE, "state" to ("PENDING" to "SKIPPED"), occurrence = "o-lost"),
                occurrenceCreated("e2", t2, "soon", "SKIPPED", "o-bad"),
                occurrenceCreated("e3", t3, "2026-12-01", "DONE", "o-odd"),
            )

        shown.map { it.title } shouldContainExactly
            listOf("1 Dec: unknown", "unknown: skipped", "unknown: skipped")
    }

    @Test
    fun `a created date written by neither the engine nor the user reads as unknown`() {
        val shown = map(occurrenceCreated("e1", t1, "2026-12-01", "CREATED", source = AuditSource.SYSTEM)).single()

        shown.title shouldBe "1 Dec: unknown"
    }

    @Test
    fun `a row of another kind or an update of a date that changes nothing visible is not an entry`() {
        val shown =
            map(
                HistoryFixtures.entry("x1", t1, "category" to "c-1", UPDATE, "name" to ("A" to "B")),
                occurrence("x2", t2, UPDATE, "transaction_id" to ("t-1" to "t-2")),
                occurrence("x3", t3, DELETE),
            )

        shown shouldBe emptyList()
    }

    @Test
    fun `a user or device with no name reads as unknown, never an id`() {
        val shown = map(created(), names = HistoryNames(emptyMap(), emptyMap(), emptyMap(), emptyMap(), emptyMap()))

        shown.single().byline shouldBe "by unknown on unknown"
        shown.single().changes shouldBe
            listOf("Name Netflix", "Amount ₹649.00", "Account unknown", "Category unknown", "Tags unknown, unknown")
    }

    // --- The names it asks for

    @Test
    fun `referencedIds lists the accounts, categories, tags, users and devices on both sides of each change`() {
        val refs =
            RecurringHistoryMapper.referencedIds(
                listOf(
                    edited("e2", t2, "account_id" to ("a-hdfc" to "a-sbi"), "to_account_id" to (null to "a-card")),
                    edited("e3", t3, "category_id" to ("c-groc" to null), "tag_ids" to ("g-trip,g-gift" to null)),
                    occurrenceCreated(
                        "e4",
                        t3,
                        "2026-12-01",
                        "SKIPPED",
                        user = UserId("u-b"),
                        device = DeviceId("d-b"),
                    ),
                ),
            )

        refs.accounts shouldBe setOf("a-hdfc", "a-sbi", "a-card")
        refs.categories shouldBe setOf("c-groc")
        refs.tags shouldBe setOf("g-gift", "g-trip")
        refs.users shouldBe setOf(akash, UserId("u-b"))
        refs.devices shouldBe setOf(pixel, DeviceId("d-b"))
    }
}
