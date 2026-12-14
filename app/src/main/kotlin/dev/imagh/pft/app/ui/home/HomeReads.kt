package dev.imagh.pft.app.ui.home

import dev.imagh.pft.app.ui.common.NEVER_TICKS
import dev.imagh.pft.budget.BudgetProgressService
import dev.imagh.pft.ledger.query.TransactionQueries
import dev.imagh.pft.ledger.settings.SettingsService
import dev.imagh.pft.recurring.RecurringCatchUp
import dev.imagh.pft.recurring.RecurringOverview
import kotlinx.coroutines.flow.StateFlow

/**
 * What [HomeViewModel] reads through and reacts to, in one plain holder so the ViewModel stays at six constructor
 * parameters (detekt's `LongParameterList` flags seven; plan D4f, §2.2 item 27, E4f). A holder, not an interface: it
 * has no second implementation, and tests build it over the real services.
 *
 * @property transactions this month's totals and the newest entries.
 * @property budgets the pinned budgets' cards (`homeCards`).
 * @property settings the audited settings, read for the pin list
 *   ([dev.imagh.pft.budget.BudgetSettingKeys.HOME_BUDGET_IDS]).
 * @property recurring the Upcoming section's read ([RecurringOverview.home], plan ED13).
 * @property recurringCatchUp confirm and skip, for the Upcoming rows' confirm sheet (plan ED15). The one writer the
 *   holder carries: the sheet is the same one the Recurring screen uses, and it writes through core only.
 * @property catchUpRuns the foreground catch-up's run counter (plan ED14): Home reads again when it ticks. A host
 *   with no trigger passes a flow that never ticks ([NEVER_TICKS]).
 */
internal class HomeReads(
    val transactions: TransactionQueries,
    val budgets: BudgetProgressService,
    val settings: SettingsService,
    val recurring: RecurringOverview,
    val recurringCatchUp: RecurringCatchUp,
    val catchUpRuns: StateFlow<Int> = NEVER_TICKS,
)
