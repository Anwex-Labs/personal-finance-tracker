package dev.imagh.pft.app.ui.recurring

import dev.imagh.pft.app.log.EntityAction
import dev.imagh.pft.app.log.EntityKind
import dev.imagh.pft.app.log.LogEvent
import dev.imagh.pft.app.log.SafeLog
import dev.imagh.pft.app.ui.common.FieldState
import dev.imagh.pft.app.ui.common.checkAmount
import dev.imagh.pft.app.ui.common.positive
import dev.imagh.pft.app.ui.transactions.RUPEE_SIGN
import dev.imagh.pft.ledger.validation.LedgerError
import dev.imagh.pft.money.PaiseFormat
import dev.imagh.pft.recurring.ConfirmAdjust
import dev.imagh.pft.recurring.DueItem
import dev.imagh.pft.recurring.RecurringCatchUp
import dev.imagh.pft.recurring.RecurringOverview
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId

/**
 * What a ViewModel that shows the confirm sheet gives its [ConfirmSheetDriver]: where the sheet lives in its state,
 * how to tell the user a write failed, and how to read again after one. Two ViewModels implement it (the Recurring
 * list and the rule detail), which is why the sheet's rules are written once, in the driver.
 */
internal interface SheetHost {
    /** The open sheet, or null. */
    val sheet: ConfirmSheetState?

    /** Replaces the sheet with [edit] of it, atomically (the host's state is updated in one step). */
    fun updateSheet(edit: (ConfirmSheetState?) -> ConfirmSheetState?)

    /** [action] failed unexpectedly: the host shows the action's fixed message once. */
    fun failed(action: EntityAction)

    /** Reads the host's screen again; the driver calls it, holding the host's lock, after a write. */
    suspend fun refresh()
}

/**
 * The confirm sheet's behaviour (plan ED15, ED16), shared by the Recurring list and the rule detail: it opens the
 * sheet for a date, applies the user's edits, and confirms or skips through [RecurringCatchUp.confirm] and
 * [RecurringCatchUp.skip], which are one audited transaction each, so a failed write leaves nothing behind.
 *
 * - **Opening.** [open] fills [ConfirmSheetState] from the rule; for an automatic date the ledger refused it first
 *   reads why, so the sheet never flashes a Confirm it cannot honour.
 * - **Editing.** [change] edits the amount or the day (ignored with no sheet or while a write is in flight);
 *   [dismiss] closes it (ignored while a write is in flight). The amount is checked by the shared amount rule when
 *   [confirm] is called.
 * - **One write.** [confirm] and [skip] set [ConfirmSheetState.working] **synchronously** and ignore a call while it
 *   is set, so a double tap is one write.
 * - **How a refusal lands.** A malformed amount is shown under the field and nothing is written. A refusal of the
 *   ledger is read as a stale screen, not an error: the date was handled elsewhere or the rule is gone (the sheet
 *   closes and the host reads again), or a record the rule uses can no longer be used (the sheet shows the reasons in
 *   place of Confirm). Any other exception leaves the sheet and what was typed as they were, tells the host
 *   ([SheetHost.failed]) and logs one enum-only `entity_action_failed` event with [EntityKind.RECURRING_RULE]. A
 *   cancellation is rethrown. Names, amounts and dates are never logged (CLAUDE.md §3.7).
 * - **Serial.** Every write runs under [serial], the host's own lock, so a read the host started earlier never
 *   overwrites what a write just changed.
 *
 * @param overview reads why a date cannot be added.
 * @param catchUp confirm and skip.
 * @param clock gives the clock for each action: its instant is "now" and its zone is the user's.
 * @param scope where the writes run (the host's `viewModelScope`).
 * @param serial the host's lock around its reads and writes.
 * @param host the host's state.
 */
internal class ConfirmSheetDriver(
    private val overview: RecurringOverview,
    private val catchUp: RecurringCatchUp,
    private val clock: () -> Clock,
    private val scope: CoroutineScope,
    private val serial: Mutex,
    private val host: SheetHost,
) {
    /**
     * Opens the sheet for [item]: a waiting date, or the rule's next date. A blocked item first has its reasons
     * read, so the sheet opens already without Confirm when its rule's records are unusable.
     */
    fun open(item: DueItem) {
        scope.launch {
            serial.withLock {
                val rule = item.rule
                val reasons =
                    if (item.blocked) {
                        blockedReasons(overview, rule.meta.id, LocalDate.now(clock()))
                    } else {
                        emptySet()
                    }
                host.updateSheet {
                    ConfirmSheetState(
                        ruleId = rule.meta.id,
                        dueDate = item.dueDate,
                        name = rule.name,
                        type = rule.type,
                        amount = FieldState(PaiseFormat.format(rule.amount).removePrefix(RUPEE_SIGN)),
                        occurredOn = item.dueDate,
                        reasons = reasons,
                        loanId = rule.loanId,
                    )
                }
            }
        }
    }

    /** Applies an edit to the open sheet; ignored with no sheet and while a confirm or skip is in flight. */
    fun change(change: SheetChange) =
        host.updateSheet { sheet -> sheet?.takeUnless { it.working }?.with(change) ?: sheet }

    /** Closes the sheet; ignored while a confirm or skip is in flight. */
    fun dismiss() = host.updateSheet { sheet -> if (sheet?.working == true) sheet else null }

    /**
     * Accepts the open sheet's date as a verified transaction for the amount and day on the sheet. A malformed
     * amount is shown under the field and nothing is written; a sheet without Confirm, or one already working, is
     * ignored.
     */
    fun confirm() {
        val sheet = host.sheet
        if (sheet == null || sheet.working || !sheet.canConfirm) return
        val checked = sheet.amount.checkAmount().positive()
        val amount = checked.value
        if (amount == null) {
            host.updateSheet { open -> open?.takeUnless { it.working }?.copy(amount = checked.state) ?: open }
        } else {
            perform(sheet, EntityAction.CONFIRM) { today, zone ->
                catchUp.confirm(sheet.ruleId, sheet.dueDate, ConfirmAdjust(amount, sheet.occurredOn), today, zone)
            }
        }
    }

    /** Declines the open sheet's date: no transaction is created. Ignored with no sheet or while one is in flight. */
    fun skip() {
        val sheet = host.sheet ?: return
        if (sheet.working) return
        perform(sheet, EntityAction.SKIP) { today, _ -> catchUp.skip(sheet.ruleId, sheet.dueDate, today) }
    }

    private fun perform(
        sheet: ConfirmSheetState,
        action: EntityAction,
        write: suspend (today: LocalDate, zone: ZoneId) -> Unit,
    ) {
        host.updateSheet { it?.copy(working = true) }
        scope.launch {
            serial.withLock {
                val now = clock()
                val today = LocalDate.now(now)
                val verdict =
                    try {
                        write(today, now.zone)
                        Verdict.Done
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: LedgerError) {
                        verdictOf(error, overview, sheet.ruleId, today)
                    } catch (_: Exception) {
                        // Deliberately broad: whatever went wrong, the user can retry, and the write is one
                        // transaction so nothing partial exists. The exception is dropped on purpose: logs and
                        // screens must not carry its text (SEC-5).
                        Verdict.Failed
                    }
                when (verdict) {
                    Verdict.Done, Verdict.Stale -> {
                        host.updateSheet { null }
                        host.refresh()
                    }
                    is Verdict.Blocked -> host.updateSheet { it?.copy(reasons = verdict.reasons, working = false) }
                    Verdict.Failed -> {
                        SafeLog.event(LogEvent.EntityActionFailed(EntityKind.RECURRING_RULE, action))
                        host.updateSheet { it?.copy(working = false) }
                        host.failed(action)
                    }
                }
            }
        }
    }
}
