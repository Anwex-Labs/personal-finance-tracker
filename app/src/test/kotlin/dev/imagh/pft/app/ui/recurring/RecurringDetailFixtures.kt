package dev.imagh.pft.app.ui.recurring

import dev.imagh.pft.ledger.entity.EntityMeta
import dev.imagh.pft.ledger.ids.DeviceId
import dev.imagh.pft.ledger.ids.OccurrenceId
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.ledger.ids.UserId
import dev.imagh.pft.recurring.Occurrence
import dev.imagh.pft.recurring.OccurrenceState
import dev.imagh.pft.recurring.RecurringRule
import dev.imagh.pft.recurring.RuleDetail
import dev.imagh.pft.recurring.TemplateProblem
import java.time.Instant
import java.time.LocalDate

/**
 * Hand-built reads and states for the rule detail's screen tests and goldens (slice E E4d): fake data only, no
 * repositories. The rules come from [RecurringFixtures]; today is 8 Dec 2026.
 */
internal object RecurringDetailFixtures {
    /** The next date of an active rule read on [RecurringFixtures.today]. */
    val january: LocalDate = LocalDate.of(2027, 1, 1)

    /** The names the fixture rule's references have. */
    val names = RuleNames(account = "HDFC", toAccount = "Savings", category = "Home", tags = listOf("Family"))

    /** One of the rule's dates: [date] ("2026-12-01") in [state], with [transaction] when it was added. */
    fun occurrence(
        rule: RecurringRule,
        date: String,
        state: OccurrenceState,
        transaction: String? = null,
    ): Occurrence {
        val at = Instant.parse("2026-11-01T00:00:00Z")
        return Occurrence(
            EntityMeta(OccurrenceId("o-$date"), at, at, UserId("u"), DeviceId("d")),
            rule.meta.id,
            LocalDate.parse(date),
            state,
            transaction?.let { TransactionId(it) },
        )
    }

    /** What one read of [rule] found: its next date, its newest dates, its unusable references and its live ones. */
    fun read(
        rule: RecurringRule,
        nextDue: LocalDate? = january,
        recent: List<Occurrence> = emptyList(),
        problems: Set<TemplateProblem> = emptySet(),
        live: Set<TransactionId> = emptySet(),
        names: RuleNames = this.names,
    ) = RecurringDetailRead(RuleDetail(rule, nextDue, recent, problems), names, live)

    /** A loaded state over [read]. */
    fun state(
        read: RecurringDetailRead?,
        sheet: ConfirmSheetState? = null,
        working: Boolean = false,
    ) = RecurringDetailUiState(
        loaded = true,
        today = RecurringFixtures.today,
        read = read,
        sheet = sheet,
        working = working,
    )
}
