package dev.imagh.pft.app.data.recurring

import dev.imagh.pft.app.data.common.MetaColumns
import dev.imagh.pft.ledger.entity.EntityMeta
import dev.imagh.pft.ledger.ids.DeviceId
import dev.imagh.pft.ledger.ids.OccurrenceId
import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.ledger.ids.UserId
import dev.imagh.pft.recurring.Occurrence
import dev.imagh.pft.recurring.OccurrenceState
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

/**
 * [OccurrenceMapper]: the stored shape of an occurrence and its fail-closed reads (slice E plan §4, ED5). An
 * unknown state, an unparsable date, or a state that disagrees with `transaction_id` (CREATED has one, the
 * others none) is refused with `IllegalStateException`; each message names the **column**, never the value.
 */
class OccurrenceMapperTest {
    private val at = Instant.parse("2026-12-01T10:00:00.123Z")
    private val millis = at.toEpochMilli()
    private val meta = EntityMeta(OccurrenceId("occ-1"), at, at, UserId("user-1"), DeviceId("device-1"))

    private fun row(
        dueDate: String = "2026-12-01",
        state: String = "PENDING",
        transactionId: String? = null,
    ) = RecurringOccurrenceEntity(
        meta = MetaColumns("occ-1", millis, millis, "user-1", "device-1", null, null),
        ruleId = "rule-1",
        dueDate = dueDate,
        state = state,
        transactionId = transactionId,
    )

    private fun refusal(row: RecurringOccurrenceEntity): String =
        shouldThrow<IllegalStateException> { OccurrenceMapper.toModel(row) }.message.orEmpty()

    @Test
    fun `each state round-trips, a created one with its transaction`() {
        listOf(
            Occurrence(meta, RecurringRuleId("rule-1"), LocalDate.of(2026, 12, 1), OccurrenceState.PENDING, null),
            Occurrence(meta, RecurringRuleId("rule-1"), LocalDate.of(2026, 12, 1), OccurrenceState.SKIPPED, null),
            Occurrence(
                meta,
                RecurringRuleId("rule-1"),
                LocalDate.of(2026, 12, 1),
                OccurrenceState.CREATED,
                TransactionId("txn-1"),
            ),
        ).forEach { model -> OccurrenceMapper.toModel(OccurrenceMapper.toRow(model)) shouldBe model }
    }

    @Test
    fun `the row holds the state by name, the date as ISO text and the transaction id`() {
        val stored =
            OccurrenceMapper.toRow(
                Occurrence(
                    meta,
                    RecurringRuleId("rule-1"),
                    LocalDate.of(2026, 2, 28),
                    OccurrenceState.CREATED,
                    TransactionId("txn-1"),
                ),
            )

        stored.state shouldBe "CREATED"
        stored.dueDate shouldBe "2026-02-28"
        stored.ruleId shouldBe "rule-1"
        stored.transactionId shouldBe "txn-1"
        stored.meta.id shouldBe "occ-1"
    }

    @Test
    fun `an unknown state fails closed naming the column and not the value`() {
        val message = refusal(row(state = SECRET))

        message shouldContain "column state"
        message shouldNotContain SECRET
    }

    @Test
    fun `an unparsable due date fails closed naming the column and not the value`() {
        val message = refusal(row(dueDate = SECRET))

        message shouldContain "column due_date"
        message shouldNotContain SECRET
    }

    @Test
    fun `a created occurrence without a transaction fails closed naming the column`() {
        refusal(row(state = "CREATED", transactionId = null)) shouldContain "column transaction_id"
    }

    @Test
    fun `a pending or skipped occurrence with a transaction fails closed naming the column and not the value`() {
        listOf("PENDING", "SKIPPED").forEach { state ->
            val message = refusal(row(state = state, transactionId = SECRET))

            message shouldContain "column transaction_id"
            message shouldNotContain SECRET
        }
    }

    private companion object {
        /** A value no message may repeat. */
        const val SECRET = "SECRET-7731"
    }
}
