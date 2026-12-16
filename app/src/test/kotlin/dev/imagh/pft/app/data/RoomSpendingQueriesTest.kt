package dev.imagh.pft.app.data

import dev.imagh.pft.app.data.QueryWorld.Companion.ist
import dev.imagh.pft.app.data.QueryWorld.Companion.rs
import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.runSuspending
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.ledger.query.SearchPage
import dev.imagh.pft.ledger.query.TimeWindow
import dev.imagh.pft.ledger.transaction.LineDraft
import dev.imagh.pft.ledger.transaction.TransactionDraft
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.TransferDraft
import dev.imagh.pft.ledger.validation.LedgerLimits
import dev.imagh.pft.money.Paise
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/**
 * The spending read through the real stack (slice D D2a): real services write, `RoomTransactionQueries.spendingBetween`
 * reads, in-memory SQLite, zone `Asia/Kolkata`. Every test seeds the rows a naive query would wrongly return (income,
 * a transfer's legs, a tombstone, a boundary instant), so dropping the type predicate, the half-open window or the
 * line filter fails one of them.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RoomSpendingQueriesTest {
    private val database = TestDatabase.create()
    private val kit = RoomTestKit(database)
    private val w = QueryWorld(kit)
    private val everything = TimeWindow.ALL

    @After
    fun closeDatabase() = database.close()

    private suspend fun ids(window: TimeWindow = everything) =
        kit.spendingQueries.spendingBetween(window).map { it.transaction.meta.id.value }

    @Test
    fun `only live expenses are read, income and both transfer legs are not`() =
        runSuspending {
            w.start()
            val expense = w.spend(ist(2026, 11, 3), w.item(rs(100))).id()
            w.earn(rs(5_000), ist(2026, 11, 4))
            kit.transfers.create(TransferDraft(w.bank.meta.id, w.savings.meta.id, Paise(rs(2_000)), ist(2026, 11, 5)))

            ids() shouldContainExactly listOf(expense)
        }

    @Test
    fun `income and a transfer on their own read as no spending at all`() =
        runSuspending {
            w.start()
            w.earn(rs(5_000), ist(2026, 11, 4))
            kit.transfers.create(TransferDraft(w.bank.meta.id, w.card.meta.id, Paise(rs(2_000)), ist(2026, 11, 5)))

            kit.spendingQueries.spendingBetween(everything).shouldBeEmpty()
        }

    @Test
    fun `a deleted expense is absent and comes back when restored`() =
        runSuspending {
            w.start()
            val kept = w.spend(ist(2026, 11, 3), w.item(rs(100))).id()
            val gone = w.spend(ist(2026, 11, 4), w.item(rs(200)))
            kit.transactions.delete(gone.transaction.meta.id)

            ids() shouldContainExactly listOf(kept)

            kit.transactions.restore(gone.transaction.meta.id)

            ids() shouldContainExactly listOf(gone.id(), kept)
        }

    @Test
    fun `the window is half open to the millisecond, start in and end out`() =
        runSuspending {
            w.start()
            val start = ist(2026, 11, 1, 0, 0)
            val end = ist(2026, 12, 1, 0, 0)
            w.spend(start.minusMillis(1), w.item(rs(1)))
            val atStart = w.spend(start, w.item(rs(2))).id()
            val lastInstant = w.spend(end.minusMillis(1), w.item(rs(3))).id()
            w.spend(end, w.item(rs(4)))

            ids(TimeWindow(start.toEpochMilli(), end.toEpochMilli())) shouldContainExactly
                listOf(lastInstant, atStart)
        }

    @Test
    fun `an open-ended window holds a future-dated expense and a closed one does not`() =
        runSuspending {
            w.start()
            val today = w.spend(ist(2026, 11, 10), w.item(rs(1))).id()
            val future = w.spend(ist(2099, 1, 1), w.item(rs(2))).id()

            val open = TimeWindow.ofDates(LocalDate.of(2026, 11, 1), null, kit.zone)
            val closed = TimeWindow.ofDates(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30), kit.zone)

            ids(open) shouldContainExactly listOf(future, today)
            ids(closed) shouldContainExactly listOf(today)
        }

    @Test
    fun `an itemised expense returns all its lines with their tags, by position`() =
        runSuspending {
            w.start()
            val saved =
                w.spend(
                    ist(2026, 11, 3),
                    w.item(rs(60), w.groceries, w.trip, w.gift),
                    w.item(rs(40), w.dining),
                )

            val entry = kit.spendingQueries.spendingBetween(everything).single()

            entry.transaction.meta.id shouldBe saved.transaction.meta.id
            entry.lines.map { it.amount.value } shouldContainExactly listOf(rs(60), rs(40))
            entry.lines.map { it.categoryId } shouldContainExactly listOf(w.groceries.meta.id, w.dining.meta.id)
            entry.lines.map { it.tagIds } shouldContainExactly
                listOf(setOf(w.trip.meta.id, w.gift.meta.id), emptySet())
        }

    @Test
    fun `a line an edit removed is absent while the expense and its other lines stay`() =
        runSuspending {
            w.start()
            val saved =
                w.spend(ist(2026, 11, 3), w.item(rs(60), w.groceries, w.trip), w.item(rs(40), w.dining, w.gift))
            val keep = saved.lines.first()
            kit.transactions.edit(
                saved.transaction.meta.id,
                TransactionDraft(
                    TransactionType.EXPENSE,
                    Paise(rs(100)),
                    ist(2026, 11, 3),
                    w.bank.meta.id,
                    lines =
                        listOf(
                            LineDraft(id = keep.meta.id, amount = Paise(rs(100)), categoryId = w.groceries.meta.id),
                        ),
                ),
            )

            val entry = kit.spendingQueries.spendingBetween(everything).single()

            entry.lines.map { it.meta.id } shouldContainExactly listOf(keep.meta.id)
            val remaining = entry.lines.single()
            remaining.tagIds.shouldBeEmpty()
        }

    @Test
    fun `newest first, and an exact tie is broken by the id ascending`() =
        runSuspending {
            w.start()
            w.row("old", ist(2026, 11, 1))
            w.row("tie-b", ist(2026, 11, 10))
            w.row("new", ist(2026, 11, 20))
            w.row("tie-c", ist(2026, 11, 10))
            w.row("tie-a", ist(2026, 11, 10))

            ids() shouldContainExactly listOf("new", "tie-a", "tie-b", "tie-c", "old")
        }

    @Test
    fun `there is no cap, so more expenses than a search fetches all come back with their lines`() =
        runSuspending {
            w.start()
            // Past MAX_SEARCH_RESULTS (what a search returns) and past SearchPage.FETCH_ROWS (what it reads), so
            // neither limit can be applied here without this failing.
            val count = SearchPage.FETCH_ROWS + 20
            val expected = (1..count).map { "e-%04d".format(it) }
            expected.forEach { w.rowWithLine(it, ist(2026, 11, 10), amount = rs(1)) }

            val read = kit.spendingQueries.spendingBetween(everything)

            (read.size > LedgerLimits.MAX_SEARCH_RESULTS) shouldBe true
            read.map { it.transaction.meta.id.value } shouldContainExactlyInAnyOrder expected
            read.all { it.lines.size == 1 } shouldBe true
            read.sumOf { entry -> entry.lines.sumOf { it.amount.value } } shouldBe rs(1) * count
        }

    @Test
    fun `text that looks like SQL in a title changes nothing about what is read`() =
        runSuspending {
            w.start()
            w.row("odd", ist(2026, 11, 3), title = "x'); DROP TABLE ledger_transaction; --")
            w.row("plain", ist(2026, 11, 2))

            ids() shouldContainExactly listOf("odd", "plain")
        }

    @Test
    fun `a converted purchase is absent and an EMI is present, and unlink brings the purchase back`() =
        runSuspending {
            w.start()
            val loan = w.newLoan()
            val plain = w.spend(ist(2026, 11, 3), w.item(rs(100))).id()
            val purchase =
                w
                    .spend(ist(2026, 11, 4), w.item(rs(5_000)))
                    .transaction.meta.id
            val emi =
                w
                    .spend(ist(2026, 11, 5), w.item(rs(700)))
                    .transaction.meta.id
            ids() shouldContainExactly listOf(emi.value, purchase.value, plain)

            kit.loanLinks.markConverted(purchase, loan)
            kit.loanLinks.linkEmi(emi, loan)

            ids() shouldContainExactly listOf(emi.value, plain)

            kit.loanLinks.unlink(purchase)

            ids() shouldContainExactly listOf(emi.value, purchase.value, plain)
        }

    @Test
    fun `an itemised converted purchase adds none of its lines`() =
        runSuspending {
            w.start()
            val loan = w.newLoan()
            val split =
                w.spend(ist(2026, 11, 3), w.item(rs(60), w.groceries, w.trip), w.item(rs(40), w.dining))
            val other = w.spend(ist(2026, 11, 4), w.item(rs(10), w.groceries))
            kit.loanLinks.markConverted(split.transaction.meta.id, loan)

            val read = kit.spendingQueries.spendingBetween(everything)

            read.map { it.transaction.meta.id.value } shouldContainExactly listOf(other.id())
            read.sumOf { entry -> entry.lines.sumOf { it.amount.value } } shouldBe rs(10)
        }

    @Test
    fun `converted purchases among more rows than a search fetches are left out and the rest all come back`() =
        runSuspending {
            w.start()
            val loan = w.newLoan()
            val count = SearchPage.FETCH_ROWS + 20
            val converted = (1..count).filter { it % 10 == 0 }.map { "e-%04d".format(it) }
            val expected = (1..count).map { "e-%04d".format(it) } - converted.toSet()
            (1..count).forEach { w.rowWithLine("e-%04d".format(it), ist(2026, 11, 10), amount = rs(1)) }
            converted.forEach { kit.loanLinks.markConverted(TransactionId(it), loan) }

            val read = kit.spendingQueries.spendingBetween(everything)

            read.map { it.transaction.meta.id.value } shouldContainExactlyInAnyOrder expected
            read.sumOf { entry -> entry.lines.sumOf { it.amount.value } } shouldBe rs(1) * expected.size
        }
}
