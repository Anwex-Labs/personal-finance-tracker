package dev.imagh.pft.app.ui.loans

import dev.imagh.pft.app.testing.RoomTestKit
import dev.imagh.pft.app.testing.TestDatabase
import dev.imagh.pft.app.testing.runSuspending
import dev.imagh.pft.ledger.ids.LoanId
import dev.imagh.pft.ledger.loan.LoanDraft
import dev.imagh.pft.money.Paise
import io.kotest.matchers.shouldBe
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.LocalDate

/**
 * [LoanHistorySource] over the real stack (slice F F6d): a loan's own rows and the names of the people who wrote
 * them, through to the mapper's entries, for a live loan and a deleted one, and nothing of another loan.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LoanHistorySourceTest {
    private val database = TestDatabase.create()
    private val kit = RoomTestKit(database)
    private val source = LoanHistorySource(kit.auditQueries, kit.identity, kit.recordNames)

    @After
    fun closeDatabase() = database.close()

    private suspend fun loan(lender: String) =
        kit.loans.create(
            LoanDraft(
                lender,
                emiAmount = Paise(24_500_00),
                firstEmiDate = LocalDate.of(2026, 1, 5),
                tenureMonths = 240,
            ),
        )

    @Test
    fun `reads a loan's rows and the names of who wrote them, a deleted loan's included, and none of another loan`() =
        runSuspending {
            val me = kit.initialise()
            val home = loan("HDFC")
            val other = loan("Axis")
            kit.clock.advance(Duration.ofMinutes(1))
            kit.loans.close(home.meta.id, LocalDate.of(2026, 12, 1))
            kit.loans.close(other.meta.id, LocalDate.of(2026, 12, 1))
            kit.clock.advance(Duration.ofMinutes(1))
            kit.loans.delete(home.meta.id)

            val read = source.read(home.meta.id)

            read.entries.all { it.entityId == home.meta.id.value } shouldBe true
            read.names.users[me.user.id] shouldBe me.user.displayName
            read.names.devices[me.device.id] shouldBe me.device.label
            LoanHistoryMapper
                .toHistory(read.entries, read.names, LoanHistoryFixtures.texts)
                .map { it.title } shouldBe listOf("Deleted", "Closed", "Created")
        }

    @Test
    fun `an unknown loan has no rows`() =
        runSuspending {
            kit.initialise()
            loan("HDFC")

            source.read(LoanId("no-such-loan")).entries shouldBe emptyList()
        }
}
