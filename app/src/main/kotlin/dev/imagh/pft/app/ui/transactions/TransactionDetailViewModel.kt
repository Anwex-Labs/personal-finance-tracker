package dev.imagh.pft.app.ui.transactions

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.imagh.pft.app.di.AppServices
import dev.imagh.pft.app.log.EntityAction
import dev.imagh.pft.app.log.EntityKind
import dev.imagh.pft.app.log.LogEvent
import dev.imagh.pft.app.log.SafeLog
import dev.imagh.pft.ledger.ids.GoalId
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.ledger.validation.LedgerError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Everything the transaction detail shows.
 *
 * @property loaded false until the transaction has been read.
 * @property notFound the transaction does not exist (unknown, deleted, malformed id, or deleted meanwhile): the
 *   screen leaves with "That transaction no longer exists".
 * @property detail the transaction with its items, once read.
 * @property names the account, category and tag names the facts use.
 * @property history the audit rows and their names, mapped to words by the screen.
 * @property zone the user's zone, for the history's times.
 * @property busy a delete or verify is under way (the screen dims its buttons).
 * @property failedAction the action that failed unexpectedly (a fixed message is shown), or null.
 * @property loanFact the "Loan" fact (an EMI of a loan, or converted into one), or null when there is no link.
 * @property loanChoices the open loans Link and Convert offer; empty when the transaction offers neither.
 * @property goalFact the "Goal" fact, or null when the transaction counts towards no goal.
 * @property goalChoices the active goals Add to goal offers; empty when the transaction does not offer it.
 * @property refusal the string resource of a fixed message about a loan or goal action core refused because the
 *   screen was stale (the loan or goal is gone, the goal is archived, the transaction is already linked, or it is not
 *   an expense), or null.
 * @property deleted the id that was deleted: the screen leaves and hands it to the screen it returns to, which
 *   offers Undo. Set once, after the write.
 */
internal data class TransactionDetailUiState(
    val loaded: Boolean = false,
    val notFound: Boolean = false,
    val detail: TransactionDetail? = null,
    val names: NameLookups = NameLookups(emptyMap(), emptyMap(), emptyMap()),
    val history: HistoryRead? = null,
    val zone: ZoneId = ZoneOffset.UTC,
    val busy: Boolean = false,
    val failedAction: EntityAction? = null,
    val deleted: String? = null,
    val loanFact: LoanFact? = null,
    val loanChoices: List<LoanChoice> = emptyList(),
    val goalFact: GoalFact? = null,
    val goalChoices: List<GoalChoice> = emptyList(),
    @StringRes val refusal: Int? = null,
)

/**
 * One transaction's detail (slice C D10): its facts, items and history, and the things to do with it: Delete (with
 * Undo, offered by the screen it returns to), Mark verified, (through navigation) Edit and Split, for an expense the
 * loan actions (F7a), and the goal actions (G6b).
 * It reads through [DetailStore] only: core services and the audit trail, nothing else.
 *
 * - **The id is untrusted text** (a navigation argument): a missing, blank, unknown or deleted one ends in
 *   [TransactionDetailUiState.notFound], never a crash. Reads are not caught: a corrupt row fails loudly.
 * - **Read on demand (D2).** It reads on construction and when the screen resumes ([onResume] skips only the first
 *   resume, which the creation read covers), so an edit made on the form shows on return. Reads and actions run one
 *   after another (a [Mutex]).
 * - **Delete.** Tombstones the transaction (a transfer: both legs) and sets [TransactionDetailUiState.deleted] so
 *   the screen can leave; it is audited by core. A transaction already gone ends in not-found.
 * - **Mark verified** is offered only for an unverified expense or income ([TransactionDetail.canVerify]); anywhere
 *   else it does nothing. It is audited by core.
 * - **Loan actions (F7a).** [link] (a [DetailLink.Loan]: Link or Convert) and [unlink] ([LinkKind.LOAN]) go through
 *   `LoanLinks` (the only writer of a transaction's loan fields), each one audited update. A link is made only when
 *   [TransactionDetail.loanActions] offers its action (an income, a transfer leg or an already linked expense is
 *   ignored); Unlink of an unlinked one is core's no-op.
 *   The loan id is the picker's choice but is still untrusted text: core judges it. What core refuses because the
 *   screen is stale is **an answer, not a failure**: nothing is logged, and [TransactionDetailUiState.refusal] holds
 *   its fixed message (the loan is gone, "Unlink it from its loan first", "Only an expense can be linked to a loan");
 *   the screen then reads again.
 * - **Goal actions (G6b).** [link] (a [DetailLink.Goal]) and [unlink] ([LinkKind.GOAL]) go through `GoalLinks` (the
 *   only writer of a transaction's goal link), gated by [TransactionDetail.goalActions]; a transfer's link is written
 *   on its incoming leg. The goal id is untrusted text that core judges. A goal that is gone or archived, a purchase
 *   converted meanwhile, and a Convert of a purchase made a contribution meanwhile are answers like the loan ones.
 *   [restoreGoal] is the Undo of a goal deleted from a detail opened from here.
 * - **Failures.** An unexpected exception leaves the screen as it was, sets [TransactionDetailUiState.failedAction]
 *   (a fixed message) and logs one enum-only `entity_action_failed kind=TRANSACTION` line; a cancellation is
 *   rethrown. No id, title, note or amount is ever logged or shown in an error.
 *
 * @param store reads the transaction and writes the actions.
 * @param clock gives the clock for each read: its zone formats the history's times.
 * @param rawId the route's id, untrusted.
 */
internal class TransactionDetailViewModel(
    private val store: DetailStore,
    private val clock: () -> Clock,
    private val rawId: String?,
) : ViewModel() {
    private val mutableState = MutableStateFlow(TransactionDetailUiState())
    private val serial = Mutex()

    /** True until the first [onResume]: the read made on construction stands in for it. */
    private var creationReadCoversResume = true

    /** The screen's state; nothing is drawn until [TransactionDetailUiState.loaded]. */
    val state: StateFlow<TransactionDetailUiState> = mutableState.asStateFlow()

    init {
        viewModelScope.launch { serial.withLock { refresh() } }
    }

    /** The screen resumed: reads again, except for the first resume after creation. Main thread only. */
    fun onResume() {
        if (creationReadCoversResume) {
            creationReadCoversResume = false
        } else {
            viewModelScope.launch { serial.withLock { refresh() } }
        }
    }

    /** Deletes the transaction; the screen then leaves with [TransactionDetailUiState.deleted]. Main thread only. */
    fun delete() =
        perform(EntityAction.DELETE) { id ->
            store.delete(id)
            mutableState.update { it.copy(busy = false, deleted = id.value) }
        }

    /** Marks the transaction verified, if it is unverified (otherwise nothing happens). Main thread only. */
    fun verify() =
        perform(EntityAction.VERIFY, { it.canVerify }) { id ->
            store.verify(id)
            refresh()
        }

    /**
     * Makes the link [target] describes (its id is untrusted text, judged by core), if the transaction offers its
     * action; otherwise nothing happens. Main thread only.
     */
    fun link(target: DetailLink) =
        perform(target.action, { target.action in it.loanActions + it.goalActions }) { id ->
            store.link(id, target)
            refresh()
        }

    /**
     * Clears the transaction's link of [kind] (for a loan, an EMI's or a conversion's). Not gated by
     * [TransactionDetail.loanActions] or [TransactionDetail.goalActions]: core's unlink of a transaction with no link
     * writes nothing, so a stale or stray call is harmless. Main thread only.
     */
    fun unlink(kind: LinkKind) =
        perform(kind.action) { id ->
            store.unlink(id, kind)
            refresh()
        }

    /**
     * Brings the goal [raw] back: the Undo of a delete made on the goal's detail opened from here, which pops to
     * this screen with the id. [raw] is untrusted text (it crossed navigation): a blank one restores nothing. An
     * audited restore, then the screen reads again. A refusal of core (the goal is unknown, or another goal has
     * taken its name since) is a stale Undo, not an error; any other exception shows
     * [TransactionDetailUiState.failedAction] ([EntityAction.RESTORE]) and logs one enum-only event. Main thread
     * only.
     */
    fun restoreGoal(raw: String) {
        if (raw.isBlank()) return
        viewModelScope.launch {
            serial.withLock {
                try {
                    store.restoreGoal(GoalId(raw))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: LedgerError) {
                    // Nothing was written and the read below shows the truth.
                } catch (_: Exception) {
                    // Deliberately broad: the restore is one audited transaction so nothing partial exists. The
                    // exception is dropped on purpose (SEC-5).
                    SafeLog.event(LogEvent.EntityActionFailed(EntityKind.GOAL, EntityAction.RESTORE))
                    mutableState.update { it.copy(failedAction = EntityAction.RESTORE) }
                    return@withLock
                }
                refresh()
            }
        }
    }

    /** The screen showed the failure message or the refusal message. */
    fun failureShown() = mutableState.update { it.copy(failedAction = null, refusal = null) }

    /**
     * Runs [write] for [action] one at a time with the reads, if the transaction is loaded, was not deleted already
     * and [allowed] agrees with it: marks the screen busy (its buttons go dim); otherwise the call is ignored. A
     * refusal core makes because the screen is stale is shown as its fixed message, any other exception as the
     * action's failure message. Main thread only.
     */
    private fun perform(
        action: EntityAction,
        allowed: (TransactionDetail) -> Boolean = { true },
        write: suspend (TransactionId) -> Unit,
    ) {
        val current = mutableState.value
        val detail = current.detail
        if (detail == null || current.deleted != null || !allowed(detail)) return
        mutableState.value = current.copy(busy = true, failedAction = null, refusal = null)
        viewModelScope.launch {
            serial.withLock {
                try {
                    write(TransactionId(detail.id))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (rule: LedgerError) {
                    val answer = mutableState.value.refusedBy(rule)
                    if (answer == null) {
                        failed(action)
                    } else {
                        mutableState.value = answer
                        // A stale screen is read again, so what it offers is true (unless the transaction is gone).
                        if (!answer.notFound) refresh()
                    }
                } catch (_: Exception) {
                    // Deliberately broad: whatever went wrong, the user can retry, and each write is one audited
                    // transaction so nothing partial exists. The exception is dropped on purpose: logs and
                    // screens must not carry its text (SEC-5).
                    failed(action)
                }
            }
        }
    }

    /** Shows [action]'s fixed failure message and logs the enums only. */
    private fun failed(action: EntityAction) {
        SafeLog.event(LogEvent.EntityActionFailed(EntityKind.TRANSACTION, action))
        mutableState.update { it.copy(busy = false, failedAction = action) }
    }

    private suspend fun refresh() {
        val now = clock()
        val zone = now.zone
        val read = rawId?.let { store.read(it, LocalDate.now(now)) }
        mutableState.update {
            if (read == null) {
                it.copy(
                    loaded = true,
                    notFound = true,
                    detail = null,
                    loanFact = null,
                    loanChoices = emptyList(),
                    goalFact = null,
                    goalChoices = emptyList(),
                    busy = false,
                    zone = zone,
                )
            } else {
                it.copy(
                    loaded = true,
                    notFound = false,
                    detail = read.detail,
                    names = read.names,
                    history = read.history,
                    loanFact = read.loanFact,
                    loanChoices = read.loanChoices,
                    goalFact = read.goalFact,
                    goalChoices = read.goalChoices,
                    busy = false,
                    zone = zone,
                )
            }
        }
    }

    companion object {
        /**
         * A factory that builds the ViewModel over [services] (there is no DI framework).
         *
         * @param clock gives the clock for the history's zone.
         * @param rawId the route's id (untrusted).
         */
        fun factory(
            services: AppServices,
            clock: () -> Clock,
            rawId: String?,
        ): ViewModelProvider.Factory =
            viewModelFactory {
                initializer {
                    val store =
                        DetailStore(
                            services.transactions,
                            services.transfers,
                            services.runner,
                            { NameLookups.read(services.accounts, services.categories, services.tags) },
                            HistorySource(
                                services.auditQueries,
                                services.identity,
                                services.recordNames,
                                services.budgetNames,
                            ),
                            DetailLinks(
                                DetailLoans(services.loanLinks, services.loans, services.loanOverview),
                                DetailGoals(services.goalLinks, services.goals, services.goalOverview),
                            ),
                        )
                    TransactionDetailViewModel(store, clock, rawId)
                }
            }
    }
}
