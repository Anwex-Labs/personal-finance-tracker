package dev.imagh.pft.ledger.fakes

import dev.imagh.pft.ledger.ids.TransactionLineId
import dev.imagh.pft.ledger.query.TimeWindow
import dev.imagh.pft.ledger.query.line
import dev.imagh.pft.ledger.query.tx
import dev.imagh.pft.ledger.transaction.Direction
import dev.imagh.pft.ledger.transaction.LedgerTransaction
import dev.imagh.pft.ledger.transaction.TransactionLine
import dev.imagh.pft.ledger.transaction.TransactionType
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

private val noon: Instant = Instant.parse("2026-11-10T12:00:00Z")

private fun at(iso: String): Instant = Instant.parse(iso)

private fun LedgerTransaction.deleted() = copy(meta = meta.copy(deletedAt = noon))

private fun TransactionLine.deleted() = copy(meta = meta.copy(deletedAt = noon))

/** A fresh in-memory ledger per test, so no test sees another's rows. */
private class World {
    private val kit = LedgerTestKit()
    val spending = InMemorySpendingQueries(kit.transactionRepository, kit.transactionLineRepository)

    suspend fun store(
        txn: LedgerTransaction,
        vararg lines: TransactionLine,
    ) {
        kit.transactionRepository.insert(txn)
        lines.forEach { kit.transactionLineRepository.insert(it) }
    }

    suspend fun ids(window: TimeWindow = TimeWindow.ALL) =
        spending.spendingBetween(window).map { it.transaction.meta.id.value }
}

/**
 * The fake behind core's budget tests is tested like code (slice D D2a): it must read exactly what
 * `RoomTransactionQueries.spendingBetween` reads, because a core test that passes on a laxer fake proves nothing.
 */
class InMemorySpendingQueriesTest :
    FunSpec({
        test("only live expenses are read: income, both transfer legs and a deleted expense are absent") {
            val w = World()
            w.store(tx("expense"), line("expense"))
            w.store(tx("income", TransactionType.INCOME), line("income"))
            w.store(tx("leg-out", TransactionType.TRANSFER, Direction.OUT, group = "g"), line("leg-out"))
            w.store(tx("leg-in", TransactionType.TRANSFER, Direction.IN, group = "g"), line("leg-in"))
            w.store(tx("gone").deleted(), line("gone"))

            w.ids() shouldContainExactly listOf("expense")
        }

        test("nothing stored reads as an empty list") {
            val w = World()
            w.spending.spendingBetween(TimeWindow.ALL).shouldBeEmpty()
        }

        test("the window is half open: an expense at the end is out and one at the start is in") {
            val w = World()
            val start = at("2026-11-01T00:00:00Z")
            val end = at("2026-12-01T00:00:00Z")
            w.store(tx("before", occurredAt = start.minusMillis(1)))
            w.store(tx("at-start", occurredAt = start))
            w.store(tx("last-instant", occurredAt = end.minusMillis(1)))
            w.store(tx("at-end", occurredAt = end))

            w.ids(TimeWindow(start.toEpochMilli(), end.toEpochMilli())) shouldContainExactly
                listOf("last-instant", "at-start")
        }

        test("an open-ended window holds a future-dated expense and a bounded one does not") {
            val w = World()
            w.store(tx("future", occurredAt = at("2099-01-01T00:00:00Z")))
            w.store(tx("today", occurredAt = noon))

            val open = TimeWindow.ofDates(LocalDate.of(2026, 11, 1), null, ZoneOffset.UTC)
            val bounded = TimeWindow.ofDates(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30), ZoneOffset.UTC)

            w.ids(open) shouldContainExactly listOf("future", "today")
            w.ids(bounded) shouldContainExactly listOf("today")
        }

        test("an entry carries all its live lines by position, and a tombstoned line is absent") {
            val w = World()
            w.store(
                tx("split"),
                line("split", position = 2, amount = 30_00, category = "c-2", tags = setOf("t-1", "t-2")),
                line("split", position = 1, amount = 70_00, category = "c-1"),
                line("split", position = 3, amount = 5_00).deleted(),
            )

            val entry = w.spending.spendingBetween(TimeWindow.ALL).single()

            entry.lines.map { it.meta.id } shouldContainExactly
                listOf(TransactionLineId("split-l1"), TransactionLineId("split-l2"))
            entry.lines.map { it.tagIds.map { tag -> tag.value }.toSet() } shouldContainExactly
                listOf(emptySet(), setOf("t-1", "t-2"))
        }

        test("a line of another transaction is never attached") {
            val w = World()
            w.store(tx("one"), line("one", amount = 10_00))
            w.store(tx("two"), line("two", amount = 20_00))

            val linesOf =
                w.spending.spendingBetween(TimeWindow.ALL).associate { entry ->
                    entry.transaction.meta.id.value to entry.lines.map { it.amount.value }
                }

            linesOf shouldBe mapOf("one" to listOf(10_00L), "two" to listOf(20_00L))
        }

        test("newest first, and an exact tie falls back to the id ascending whatever the insertion order") {
            val w = World()
            w.store(tx("old", occurredAt = at("2026-11-01T00:00:00Z")))
            w.store(tx("tie-b", occurredAt = noon))
            w.store(tx("new", occurredAt = at("2026-11-20T00:00:00Z")))
            w.store(tx("tie-c", occurredAt = noon))
            w.store(tx("tie-a", occurredAt = noon))

            w.ids() shouldContainExactly listOf("new", "tie-a", "tie-b", "tie-c", "old")
        }

        test("a converted purchase is absent, with and without it the rest reads the same, and an EMI is present") {
            val w = World()
            w.store(tx("plain"), line("plain"))
            w.store(tx("emi", emiOf = "loan-1"), line("emi"))
            w.ids() shouldContainExactly listOf("emi", "plain")

            w.store(tx("converted", convertedTo = "loan-1"), line("converted"))

            w.ids() shouldContainExactly listOf("emi", "plain")
        }

        test("an itemised converted purchase adds none of its lines") {
            val w = World()
            w.store(
                tx("split", convertedTo = "loan-1", amount = 100_00),
                line("split", 1, 60_00, category = "c-1"),
                line("split", 2, 40_00, category = "c-2"),
            )

            w.spending.spendingBetween(TimeWindow.ALL).shouldBeEmpty()
        }
    })
