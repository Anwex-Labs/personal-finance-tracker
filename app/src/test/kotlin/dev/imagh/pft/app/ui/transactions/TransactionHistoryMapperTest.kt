package dev.imagh.pft.app.ui.transactions

import dev.imagh.pft.app.ui.common.HistoryEntry
import dev.imagh.pft.app.ui.common.HistoryNames
import dev.imagh.pft.app.ui.transactions.HistoryFixtures.IN_LEG
import dev.imagh.pft.app.ui.transactions.HistoryFixtures.TXN
import dev.imagh.pft.app.ui.transactions.HistoryFixtures.akash
import dev.imagh.pft.app.ui.transactions.HistoryFixtures.line
import dev.imagh.pft.app.ui.transactions.HistoryFixtures.names
import dev.imagh.pft.app.ui.transactions.HistoryFixtures.pixel
import dev.imagh.pft.app.ui.transactions.HistoryFixtures.texts
import dev.imagh.pft.app.ui.transactions.HistoryFixtures.txn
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
 * [TransactionHistoryMapper] (slice C D10): audit rows of a transaction and its items become labelled history.
 * Pure, so no resources and no database: the words come from [HistoryFixtures.texts], the names from
 * [HistoryFixtures.names].
 */
class TransactionHistoryMapperTest {
    private fun map(
        vararg entries: AuditEntry,
        names: HistoryNames = HistoryFixtures.names,
        incoming: String? = null,
    ): List<HistoryEntry> = TransactionHistoryMapper.toHistory(entries.toList(), names, texts, incoming)

    private fun only(
        vararg entries: AuditEntry,
        names: HistoryNames = HistoryFixtures.names,
    ): HistoryEntry = map(*entries, names = names).single()

    private val t1 = "2026-11-10T06:00:00Z"
    private val t2 = "2026-11-11T06:00:00Z"

    // --- Transaction rows

    @Test
    fun `an amount change reads Amount from-arrow-to`() {
        val shown = only(txn("e1", t1, UPDATE, "amount" to ("20000" to "25000")))

        shown.title shouldBe "Edited"
        shown.changes shouldBe listOf("Amount ₹200.00 → ₹250.00")
    }

    @Test
    fun `the creation, the delete and the restore are named and carry no change lines`() {
        val shown =
            map(
                txn("e1", t1, CREATE, "amount" to (null to "20000"), "title" to (null to "Lunch")),
                txn("e2", t2, DELETE, "amount" to ("20000" to null)),
                txn("e3", "2026-11-12T06:00:00Z", RESTORE, "amount" to (null to "20000")),
            )

        shown.map { it.title to it.changes } shouldBe
            listOf("Restored" to emptyList(), "Deleted" to emptyList(), "Created" to emptyList())
    }

    @Test
    fun `every shown field of a transaction reads in its own words, an unset side as none`() {
        val shown =
            only(
                txn(
                    "e1",
                    t1,
                    UPDATE,
                    "type" to ("EXPENSE" to "INCOME"),
                    "amount" to ("100" to "200"),
                    "occurred_at" to ("2026-11-09T06:00:00Z" to "2026-11-10T06:00:00Z"),
                    "account_id" to ("a-hdfc" to "a-sbi"),
                    "title" to (null to "Lunch"),
                    "description" to ("Old" to null),
                    "bank_ref" to (null to "UTR1"),
                    "state" to ("UNVERIFIED" to "VERIFIED"),
                    "budget_ids" to (null to "b-goa"),
                ),
            )

        shown.changes shouldBe
            listOf(
                "Type Expense → Income",
                "Amount ₹1.00 → ₹2.00",
                "Date 9 Nov 2026 → 10 Nov 2026",
                "Account HDFC → SBI",
                "Title none → Lunch",
                "Description Old → none",
                "Bank ref none → UTR1",
                "Budgets none → Goa trip",
                "Status Unverified → Verified",
            )
    }

    @Test
    fun `changes come out in one fixed order whatever order the audit row stored them in`() {
        val shown =
            only(
                txn(
                    "e1",
                    t1,
                    UPDATE,
                    "state" to ("UNVERIFIED" to "VERIFIED"),
                    "title" to ("A" to "B"),
                    "amount" to ("1" to "2"),
                ),
            )

        shown.changes shouldBe listOf("Amount ₹0.01 → ₹0.02", "Title A → B", "Status Unverified → Verified")
    }

    @Test
    fun `fields that are not for the user stay out, and a row with nothing to show is not an entry`() {
        val shown =
            map(
                txn("e1", t1, UPDATE, "direction" to ("OUT" to "IN"), "source_message_id" to (null to "m-1")),
                txn("e2", t2, UPDATE, "account_fragment" to (null to "1234"), "transfer_group_id" to (null to "g")),
            )

        shown shouldBe emptyList()
    }

    @Test
    fun `a value that is not what the rules write reads as unknown, never as the raw text`() {
        val shown =
            only(
                txn(
                    "e1",
                    t1,
                    UPDATE,
                    "amount" to ("abc" to "12x"),
                    "state" to ("MAYBE" to "VERIFIED"),
                    "type" to ("WEIRD" to "EXPENSE"),
                    "occurred_at" to ("yesterday" to "2026-11-10T06:00:00Z"),
                ),
            )

        shown.changes shouldBe
            listOf(
                "Type unknown → Expense",
                "Amount unknown → unknown",
                "Date unknown → 10 Nov 2026",
                "Status unknown → Verified",
            )
    }

    // --- Items

    @Test
    fun `an item change reads Item n, the field, from-arrow-to, with the names of the categories`() {
        val shown =
            map(
                line("e1", t1, "l-1", CREATE, "position" to (null to "2"), "category_id" to (null to "c-groc")),
                line("e2", t2, "l-1", UPDATE, "category_id" to ("c-groc" to "c-stat")),
            ).first()

        shown.title shouldBe "Edited"
        shown.changes shouldBe listOf("Item 2 · Category Groceries → Stationery")
    }

    @Test
    fun `a removed item reads Item n removed, with the position it had when it went`() {
        val shown =
            map(
                line("e1", t1, "l-3", CREATE, "position" to (null to "3"), "amount" to (null to "500")),
                line(
                    "e2",
                    t2,
                    "l-3",
                    DELETE,
                    "position" to ("3" to null),
                    "amount" to ("500" to null),
                    "transaction_id" to (TXN to null),
                ),
            ).first()

        shown.title shouldBe "Item 3 removed"
        shown.changes shouldBe emptyList()
    }

    @Test
    fun `an item keeps the position it last had, so renumbering after a removal is followed`() {
        val shown =
            map(
                line("e1", t1, "l-3", CREATE, "position" to (null to "3")),
                line("e2", "2026-11-10T07:00:00Z", "l-3", UPDATE, "position" to ("3" to "2")),
                line("e3", t2, "l-3", UPDATE, "note" to (null to "pen")),
            )

        shown.first().changes shouldBe listOf("Item 2 · Note none → pen")
        // The position-only renumbering is not an entry of its own.
        shown.map { it.title } shouldBe listOf("Edited", "Item 3 added")
    }

    @Test
    fun `an item added later lists what it was added with`() {
        val shown =
            only(
                line(
                    "e1",
                    t1,
                    "l-2",
                    CREATE,
                    "position" to (null to "2"),
                    "amount" to (null to "30000"),
                    "category_id" to (null to "c-stat"),
                    "tag_ids" to (null to "g-gift,g-trip"),
                    "note" to (null to "pens"),
                    "transaction_id" to (null to TXN),
                ),
            )

        shown.title shouldBe "Item 2 added"
        shown.changes shouldBe listOf("Amount ₹300.00", "Category Stationery", "Tags Gift, Trip", "Note pens")
    }

    @Test
    fun `a tag ids change becomes tag names, sorted by name without regard to case`() {
        val shown =
            map(
                line("e1", t1, "l-1", CREATE, "position" to (null to "1")),
                line("e2", t2, "l-1", UPDATE, "tag_ids" to ("g-trip,g-cash" to "g-gift,g-cash")),
            ).first()

        shown.changes shouldBe listOf("Item 1 · Tags cash, Trip → cash, Gift")
    }

    @Test
    fun `a budget ids change becomes budget names, sorted by name without regard to case, not by id`() {
        val shown =
            only(txn("e1", t1, UPDATE, "budget_ids" to ("b-goa,b-old" to "b-goa,b-old,b-wed")))

        shown.changes shouldBe listOf("Budgets archived trip, Goa trip → archived trip, Goa trip, Wedding")
    }

    @Test
    fun `removing every budget reads none`() {
        val shown = only(txn("e1", t1, UPDATE, "budget_ids" to ("b-goa" to null)))

        shown.changes shouldBe listOf("Budgets Goa trip → none")
    }

    @Test
    fun `a budget with no name, such as one that was never stored, reads as unknown, never as its id`() {
        val shown = only(txn("e1", t1, UPDATE, "budget_ids" to ("b-gone,b-goa" to "b-goa")))

        shown.changes shouldBe listOf("Budgets Goa trip, unknown → Goa trip")
        shown.changes.joinToString().contains("b-gone") shouldBe false
    }

    @Test
    fun `clearing every tag reads none`() {
        val shown =
            map(
                line("e1", t1, "l-1", CREATE, "position" to (null to "1")),
                line("e2", t2, "l-1", UPDATE, "tag_ids" to ("g-trip" to null)),
            ).first()

        shown.changes shouldBe listOf("Item 1 · Tags Trip → none")
    }

    @Test
    fun `an item with no known position reads as an item, not as a number`() {
        val shown = only(line("e1", t1, "l-9", UPDATE, "note" to ("a" to "b")))

        shown.changes shouldBe listOf("An item · Note a → b")
    }

    // --- Names: nothing raw

    @Test
    fun `an id with no name reads as unknown, so no raw id is ever shown`() {
        val shown =
            map(
                txn("e1", t1, UPDATE, "account_id" to ("a-gone-1" to "a-gone-2")),
                line(
                    "e2",
                    t2,
                    "l-1",
                    UPDATE,
                    "category_id" to ("c-gone" to "c-stat"),
                    "tag_ids" to ("g-gone,g-trip" to null),
                ),
                names = names,
            )

        val everything = shown.flatMap { listOf(it.title, it.byline, it.time) + it.changes }.joinToString("\n")
        shown.flatMap { it.changes } shouldBe
            listOf(
                "An item · Category unknown → Stationery",
                "An item · Tags Trip, unknown → none",
                "Account unknown → unknown",
            )
        listOf("a-gone", "c-gone", "g-gone", "l-1", TXN).forEach { everything.contains(it) shouldBe false }
    }

    @Test
    fun `referencedIds names every account, category, tag, user and device the entries point at`() {
        val refs =
            TransactionHistoryMapper.referencedIds(
                listOf(
                    txn("e1", t1, UPDATE, "account_id" to ("a-1" to "a-2")),
                    line(
                        "e2",
                        t1,
                        "l-1",
                        CREATE,
                        "category_id" to (null to "c-1"),
                        "tag_ids" to ("g-1,g-2" to "g-3"),
                    ),
                    txn("e3", t2, DELETE, "account_id" to ("a-3" to null)),
                ),
            )

        refs.accounts shouldBe setOf("a-1", "a-2", "a-3")
        refs.categories shouldBe setOf("c-1")
        refs.tags shouldBe setOf("g-1", "g-2", "g-3")
        refs.users shouldBe setOf(akash)
        refs.devices shouldBe setOf(pixel)
    }

    @Test
    fun `referencedIds also lists every budget on both sides of a budget ids change`() {
        val refs =
            TransactionHistoryMapper.referencedIds(
                listOf(
                    txn("e1", t1, UPDATE, "budget_ids" to ("b-1,b-2" to "b-2,b-3")),
                    txn("e2", t2, UPDATE, "budget_ids" to ("b-4" to null)),
                ),
            )

        refs.budgets shouldBe setOf("b-1", "b-2", "b-3", "b-4")
    }

    // --- Loan links (F7a)

    @Test
    fun `linking an expense to a loan reads Linked to loan with its name, unlinking reads Unlinked from loan`() {
        val shown =
            map(
                txn("e1", t1, UPDATE, "loan_id" to (null to "l-home")),
                txn("e2", t2, UPDATE, "loan_id" to ("l-home" to null)),
            )

        shown.map { it.title to it.changes } shouldBe
            listOf("Edited" to listOf("Unlinked from loan"), "Edited" to listOf("Linked to loan Home loan"))
    }

    @Test
    fun `moving a link to another loan reads as linked to the new loan`() {
        only(txn("e1", t1, UPDATE, "loan_id" to ("l-home" to "l-phone"))).changes shouldBe
            listOf("Linked to loan iPhone EMI")
    }

    @Test
    fun `converting a purchase reads Converted to EMI with the loan's name, undoing it reads Conversion undone`() {
        val shown =
            map(
                txn("e1", t1, UPDATE, "neutralised_by_loan_id" to (null to "l-phone")),
                txn("e2", t2, UPDATE, "neutralised_by_loan_id" to ("l-phone" to null)),
            )

        shown.map { it.changes } shouldBe listOf(listOf("Conversion undone"), listOf("Converted to EMI · iPhone EMI"))
    }

    @Test
    fun `a loan with no name or an unreadable id reads as unknown, never as its id`() {
        val shown =
            map(
                txn("e1", t1, UPDATE, "loan_id" to (null to "l-gone")),
                txn("e2", t2, UPDATE, "neutralised_by_loan_id" to (null to "")),
            )

        shown.map { it.changes } shouldBe listOf(listOf("Converted to EMI · unknown"), listOf("Linked to loan unknown"))
    }

    @Test
    fun `a loan change comes after the other changed fields of the row, the link before the conversion`() {
        val shown =
            only(
                txn(
                    "e1",
                    t1,
                    UPDATE,
                    "neutralised_by_loan_id" to (null to "l-phone"),
                    "loan_id" to ("l-home" to null),
                    "amount" to ("100" to "200"),
                ),
            )

        shown.changes shouldBe
            listOf("Amount ₹1.00 → ₹2.00", "Unlinked from loan", "Converted to EMI · iPhone EMI")
    }

    @Test
    fun `a transaction created already linked is just Created, as any creation`() {
        only(txn("e1", t1, CREATE, "loan_id" to (null to "l-home"))).changes shouldBe emptyList()
    }

    @Test
    fun `referencedIds lists every loan on both sides of a loan link change`() {
        val refs =
            TransactionHistoryMapper.referencedIds(
                listOf(
                    txn("e1", t1, UPDATE, "loan_id" to ("l-1" to "l-2")),
                    txn("e2", t2, UPDATE, "neutralised_by_loan_id" to (null to "l-3")),
                ),
            )

        refs.loans shouldBe setOf("l-1", "l-2", "l-3")
    }

    // --- Goal links (G6b)

    @Test
    fun `adding to a goal reads Added to goal with its name, removing reads Removed from goal`() {
        val shown =
            map(
                txn("e1", t1, UPDATE, "goal_id" to (null to "o-fund")),
                txn("e2", t2, UPDATE, "goal_id" to ("o-fund" to null)),
            )

        shown.map { it.title to it.changes } shouldBe
            listOf("Edited" to listOf("Removed from goal"), "Edited" to listOf("Added to goal Emergency fund"))
    }

    @Test
    fun `a move to another goal reads as added to the new goal`() {
        only(txn("e1", t1, UPDATE, "goal_id" to ("o-fund" to "o-car"))).changes shouldBe listOf("Added to goal Car")
    }

    @Test
    fun `a goal with no name reads as unknown, never as its id`() {
        only(txn("e1", t1, UPDATE, "goal_id" to (null to "o-gone"))).changes shouldBe listOf("Added to goal unknown")
    }

    @Test
    fun `a goal change comes after the loan change of the same row`() {
        val shown =
            only(txn("e1", t1, UPDATE, "goal_id" to (null to "o-car"), "loan_id" to (null to "l-home")))

        shown.changes shouldBe listOf("Linked to loan Home loan", "Added to goal Car")
    }

    @Test
    fun `a transfer's goal is read from the incoming leg's own rows`() {
        val shown =
            map(
                txn("e1", t1, UPDATE, "goal_id" to (null to "o-fund"), entityId = IN_LEG),
                txn("e2", t2, UPDATE, "goal_id" to ("o-fund" to null), entityId = IN_LEG),
                incoming = IN_LEG,
            )

        shown.map { it.changes } shouldBe
            listOf(listOf("Removed from goal"), listOf("Added to goal Emergency fund"))
    }

    @Test
    fun `referencedIds lists every goal on both sides of a goal link change`() {
        val refs =
            TransactionHistoryMapper.referencedIds(
                listOf(
                    txn("e1", t1, UPDATE, "goal_id" to ("o-1" to "o-2")),
                    txn("e2", t2, UPDATE, "goal_id" to (null to "o-3")),
                ),
            )

        refs.goals shouldBe setOf("o-1", "o-2", "o-3")
    }

    // --- Byline, time, order

    @Test
    fun `the byline reads by user on device, and the time is the entry's own`() {
        val shown = only(txn("e1", t1, UPDATE, "amount" to ("1" to "2")))

        shown.byline shouldBe "by Akash on Pixel"
        shown.time shouldBe "10 Nov 2026, 06:00"
    }

    @Test
    fun `a user or device with no name reads as unknown, never as its id`() {
        val shown =
            only(
                HistoryFixtures.entry(
                    "e1",
                    t1,
                    "ledger_transaction" to TXN,
                    UPDATE,
                    "amount" to ("1" to "2"),
                    user = UserId("u-gone"),
                    device = DeviceId("d-gone"),
                ),
            )

        shown.byline shouldBe "by unknown on unknown"
    }

    @Test
    fun `newest first, whatever order the rows are handed in, with ties on time ordered by entry id`() {
        val shown =
            map(
                txn("e-9", t2, UPDATE, "title" to ("c" to "d")),
                txn("e-1", t1, UPDATE, "title" to ("a" to "b")),
                txn("e-5", t2, UPDATE, "title" to ("b" to "c")),
            )

        // t2 holds e-5 and e-9: the later id is the newer row, so it comes first.
        shown.map { it.changes.single() } shouldBe listOf("Title c → d", "Title b → c", "Title a → b")
    }

    // --- Transfers

    @Test
    fun `a transfer names its two accounts, the destination coming from the incoming leg's own rows`() {
        val shown =
            map(
                txn("e1", t1, UPDATE, "account_id" to ("a-hdfc" to "a-sbi"), "amount" to ("100" to "200")),
                txn(
                    "e2",
                    t1,
                    UPDATE,
                    "account_id" to ("a-sbi" to "a-hdfc"),
                    "amount" to ("100" to "200"),
                    entityId = IN_LEG,
                ),
                incoming = IN_LEG,
            )

        // The incoming leg adds only its account; its other fields repeat the outgoing leg's.
        shown.map { it.changes } shouldBe
            listOf(
                listOf("To account SBI → HDFC"),
                listOf("Amount ₹1.00 → ₹2.00", "From account HDFC → SBI"),
            )
    }

    @Test
    fun `the incoming leg's own creation, delete and restore are not entries of their own`() {
        val shown =
            map(
                txn("e1", t1, CREATE, "amount" to (null to "100")),
                txn("e2", t1, CREATE, "amount" to (null to "100"), entityId = IN_LEG),
                txn("e3", t2, DELETE, "amount" to ("100" to null)),
                txn("e4", t2, DELETE, "amount" to ("100" to null), entityId = IN_LEG),
                incoming = IN_LEG,
            )

        shown.map { it.title } shouldBe listOf("Deleted", "Created")
    }
}
