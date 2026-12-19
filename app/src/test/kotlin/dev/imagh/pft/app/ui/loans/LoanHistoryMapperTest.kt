package dev.imagh.pft.app.ui.loans

import dev.imagh.pft.app.ui.common.HistoryEntry
import dev.imagh.pft.app.ui.common.HistoryNames
import dev.imagh.pft.app.ui.loans.LoanHistoryFixtures.created
import dev.imagh.pft.app.ui.loans.LoanHistoryFixtures.loan
import dev.imagh.pft.app.ui.loans.LoanHistoryFixtures.texts
import dev.imagh.pft.app.ui.transactions.HistoryFixtures.akash
import dev.imagh.pft.app.ui.transactions.HistoryFixtures.pixel
import dev.imagh.pft.ledger.audit.AuditAction.CREATE
import dev.imagh.pft.ledger.audit.AuditAction.DELETE
import dev.imagh.pft.ledger.audit.AuditAction.RESTORE
import dev.imagh.pft.ledger.audit.AuditAction.UPDATE
import dev.imagh.pft.ledger.audit.AuditEntry
import dev.imagh.pft.ledger.ids.DeviceId
import dev.imagh.pft.ledger.ids.UserId
import io.kotest.matchers.shouldBe
import org.junit.Test

/**
 * [LoanHistoryMapper] (slice F F6d, plan FD14): the audit rows of a loan become labelled history. Pure, so no
 * resources and no database: the words come from [LoanHistoryFixtures.texts], the names from
 * [LoanHistoryFixtures.names].
 */
class LoanHistoryMapperTest {
    private fun map(
        vararg entries: AuditEntry,
        names: HistoryNames = LoanHistoryFixtures.names,
    ): List<HistoryEntry> = LoanHistoryMapper.toHistory(entries.toList(), names, texts)

    private val t1 = "2026-11-01T06:00:00Z"
    private val t2 = "2026-11-10T06:00:00Z"
    private val t3 = "2026-12-01T06:00:00Z"

    private fun edit(vararg changes: Pair<String, Pair<String?, String?>>) = loan("e2", t2, UPDATE, *changes)

    // --- Created

    private val createdLines =
        listOf(
            "Lender HDFC Bank",
            "Name Home loan",
            "EMI ₹24,500.00",
            "Tenure 240 months",
            "Principal ₹50,00,000.00",
            "Interest rate 8.55%",
            "First EMI 5 Jan 2023",
            "EMIs already paid 36",
            "Loan account ··4321",
        )

    @Test
    fun `a creation lists every part the loan was created with, in a fixed order`() {
        val shown = map(created()).single()

        shown.title shouldBe "Created"
        shown.changes shouldBe createdLines
        shown.byline shouldBe "by Akash on Pixel"
        shown.time shouldBe "1 Nov 2026, 06:00"
    }

    @Test
    fun `a creation with only the required parts lists those, and no zero EMIs already paid`() {
        val shown =
            map(
                loan(
                    "e1",
                    t1,
                    CREATE,
                    "lender" to (null to "Axis"),
                    "emi_amount" to (null to "100000"),
                    "first_emi_date" to (null to "2026-02-01"),
                    "emis_before_tracking" to (null to "0"),
                ),
            ).single()

        shown.changes shouldBe listOf("Lender Axis", "EMI ₹1,000.00", "First EMI 1 Feb 2026")
    }

    // --- Edited

    @Test
    fun `an EMI change reads old to new as money`() {
        val shown = map(created(), edit("emi_amount" to ("2450000" to "2500000")))

        shown.first().title shouldBe "Edited"
        shown.first().changes shouldBe listOf("EMI ₹24,500.00 → ₹25,000.00")
    }

    @Test
    fun `a tenure change reads the two numbers and the unit once`() {
        map(edit("tenure_months" to ("240" to "228"))).single().changes shouldBe listOf("Tenure 240 → 228 months")
        map(edit("tenure_months" to ("12" to "1"))).single().changes shouldBe listOf("Tenure 12 → 1 month")
    }

    @Test
    fun `a tenure with a missing side reads none for it`() {
        map(edit("tenure_months" to (null to "228"))).single().changes shouldBe listOf("Tenure none → 228 months")
        map(edit("tenure_months" to ("240" to null))).single().changes shouldBe listOf("Tenure 240 → none")
    }

    @Test
    fun `the other editable fields read old to new, in a fixed order, whatever order the row holds them`() {
        val shown =
            map(
                edit(
                    "account_fragment" to ("4321" to null),
                    "interest_rate_bps" to ("855" to "900"),
                    "principal" to (null to "100000"),
                    "name" to ("Home loan" to "Flat"),
                    "lender" to ("HDFC Bank" to "Axis"),
                ),
            ).single()

        shown.changes shouldBe
            listOf(
                "Lender HDFC Bank → Axis",
                "Name Home loan → Flat",
                "Principal none → ₹1,000.00",
                "Interest rate 8.55% → 9%",
                "Loan account ··4321 → none",
            )
    }

    @Test
    fun `a value that does not read is unknown, never the raw text`() {
        val shown =
            map(
                edit(
                    "emi_amount" to ("2450000" to "twenty"),
                    "tenure_months" to ("abc" to "0"),
                    "principal" to ("1e9" to "100000"),
                    "interest_rate_bps" to ("855" to "10001"),
                    "account_fragment" to ("12ab" to "123"),
                ),
            ).single()

        shown.changes shouldBe
            listOf(
                "EMI ₹24,500.00 → unknown",
                "Tenure unknown → unknown",
                "Principal unknown → ₹1,000.00",
                "Interest rate 8.55% → unknown",
                "Loan account unknown → unknown",
            )
    }

    @Test
    fun `a rate of nothing and the longest tenure are values, not unknown`() {
        map(edit("interest_rate_bps" to ("855" to "0"))).single().changes shouldBe listOf("Interest rate 8.55% → 0%")
        map(edit("tenure_months" to ("240" to "600"))).single().changes shouldBe listOf("Tenure 240 → 600 months")
    }

    @Test
    fun `a tenure beyond the limit and a negative rate are unknown too`() {
        val shown =
            map(edit("tenure_months" to ("240" to "601"), "interest_rate_bps" to ("855" to "-1"))).single()

        shown.changes shouldBe listOf("Tenure 240 → unknown", "Interest rate 8.55% → unknown")
    }

    @Test
    fun `an unreadable first EMI date and count of earlier EMIs in a creation read as unknown`() {
        val shown =
            map(
                loan(
                    "e1",
                    t1,
                    CREATE,
                    "lender" to (null to "Axis"),
                    "first_emi_date" to (null to "not a date"),
                    "emis_before_tracking" to (null to "many"),
                ),
            ).single()

        shown.changes shouldBe listOf("Lender Axis", "First EMI unknown", "EMIs already paid unknown")
    }

    @Test
    fun `an update that changes nothing the user can see is not an entry, and no column name leaks`() {
        map(
            created(),
            edit("first_emi_date" to ("2023-01-05" to "2023-02-05"), "emis_before_tracking" to ("36" to "40")),
            loan("e3", t3, UPDATE, "some_future_column" to ("a" to "b"), "emi_amount" to ("2450000" to "2500000")),
        ).let { shown ->
            shown.map { it.title } shouldBe listOf("Edited", "Created")
            shown.first().changes shouldBe listOf("EMI ₹24,500.00 → ₹25,000.00")
            shown.flatMap { it.changes + it.title }.none { "column" in it || "_" in it } shouldBe true
        }
    }

    // --- Closed and reopened

    @Test
    fun `closing a loan is a Closed entry with no lines`() {
        val shown = map(created(), edit("closed_on" to (null to "2026-12-01")))

        shown.first().title shouldBe "Closed"
        shown.first().changes shouldBe emptyList()
    }

    @Test
    fun `reopening a loan is a Reopened entry with no lines`() {
        val shown = map(created(), edit("closed_on" to ("2026-12-01" to null)))

        shown.first().title shouldBe "Reopened"
        shown.first().changes shouldBe emptyList()
    }

    @Test
    fun `a row that closes the loan and changes the EMI is a Closed entry that keeps the EMI line`() {
        val shown = map(edit("closed_on" to (null to "2026-12-01"), "emi_amount" to ("100" to "200"))).single()

        shown.title shouldBe "Closed"
        shown.changes shouldBe listOf("EMI ₹1.00 → ₹2.00")
    }

    // --- Deleted and restored

    @Test
    fun `a delete and a restore read as Deleted and Restored with no lines`() {
        val shown = map(created(), loan("e2", t2, DELETE), loan("e3", t3, RESTORE))

        shown.map { it.title to it.changes } shouldBe
            listOf("Restored" to emptyList(), "Deleted" to emptyList(), "Created" to createdLines)
    }

    // --- Order, people, other records

    @Test
    fun `entries are newest first by time then entry id, whatever order the rows come in`() {
        val shown =
            map(
                loan("b-2", t2, UPDATE, "emi_amount" to ("100" to "200")),
                loan("a-2", t2, UPDATE, "emi_amount" to ("200" to "300")),
                created(id = "z-1", at = t1),
                loan("c-3", t3, UPDATE, "closed_on" to (null to "2026-12-01")),
            )

        shown.map { it.title to it.changes.firstOrNull() } shouldBe
            listOf(
                "Closed" to null,
                "Edited" to "EMI ₹1.00 → ₹2.00",
                "Edited" to "EMI ₹2.00 → ₹3.00",
                "Created" to "Lender HDFC Bank",
            )
    }

    @Test
    fun `a user or device with no name reads as unknown, never an id`() {
        val stranger = loan("e1", t1, DELETE).copy(userId = UserId("u-gone"), deviceId = DeviceId("d-gone"))

        map(stranger).single().byline shouldBe "by unknown on unknown"
        map(created().copy(userId = akash, deviceId = DeviceId("d-gone"))).single().byline shouldBe
            "by Akash on unknown"
    }

    @Test
    fun `a row of another kind of record is not part of the history`() {
        map(created(), LoanHistoryFixtures.otherKind("e2", t2)).map { it.title } shouldBe listOf("Created")
    }

    @Test
    fun `the ids to read are the users and devices of the rows, and no other kind of record`() {
        val refs =
            LoanHistoryMapper.referencedIds(
                listOf(created(), loan("e2", t2, DELETE).copy(userId = UserId("u-b"), deviceId = DeviceId("d-b"))),
            )

        refs.users shouldBe setOf(akash, UserId("u-b"))
        refs.devices shouldBe setOf(pixel, DeviceId("d-b"))
        (refs.accounts + refs.categories + refs.tags + refs.budgets) shouldBe emptySet()
    }
}
