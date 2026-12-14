package dev.imagh.pft.app.ui.recurring

import dev.imagh.pft.ledger.ids.RecurringRuleId
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.recurring.RecurringOverview
import kotlinx.coroutines.CancellationException
import java.time.LocalDate

/** How a confirm or skip of the sheet's date ended, as far as the sheet is concerned. */
internal sealed interface Verdict {
    /** The write went through. */
    data object Done : Verdict

    /** The date was handled elsewhere, is no longer actionable, or its rule is gone: close and read again. */
    data object Stale : Verdict

    /** A record the rule uses can no longer be used: the sheet shows [reasons] in place of Confirm. */
    data class Blocked(
        val reasons: Set<BlockedReason>,
    ) : Verdict

    /** Anything else: the user is told once and the sheet stays as it was. */
    data object Failed : Verdict
}

/**
 * What a refusal of core's confirm or skip means for the sheet (plan ED5, ED11). The ledger errors a confirm can
 * raise are ambiguous on their own (a `NotFound` is the rule or one of its records), so the rule is read again:
 * gone is [Verdict.Stale], unusable records are [Verdict.Blocked], and a rule that reads fine with no unusable
 * record is [Verdict.Failed] (nothing the user can fix on the sheet). Whatever the re-read itself throws is
 * [Verdict.Failed] too; a cancellation is rethrown. An amount error of core is not a case: the field's own check
 * (the shared amount rule over the same limits) has already refused anything core would, so it would be a bug, and
 * a bug is [Verdict.Failed].
 */
internal suspend fun verdictOf(
    error: LedgerError,
    overview: RecurringOverview,
    ruleId: RecurringRuleId,
    today: LocalDate,
): Verdict =
    when (error) {
        is LedgerError.AlreadyHandled, is LedgerError.InvalidRange -> Verdict.Stale
        else ->
            try {
                val detail = overview.detail(ruleId, today)
                when {
                    detail == null -> Verdict.Stale
                    detail.problems.isEmpty() -> Verdict.Failed
                    else -> Verdict.Blocked(detail.problems.mapTo(HashSet()) { BlockedReason(it.record, it.state) })
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                Verdict.Failed
            }
    }

/**
 * The unusable records of [ruleId] as the sheet states them, once each (two deleted tags are one reason); empty
 * when the rule is fine or gone.
 */
internal suspend fun blockedReasons(
    overview: RecurringOverview,
    ruleId: RecurringRuleId,
    today: LocalDate,
): Set<BlockedReason> =
    overview
        .detail(ruleId, today)
        ?.problems
        .orEmpty()
        .mapTo(HashSet()) { BlockedReason(it.record, it.state) }
