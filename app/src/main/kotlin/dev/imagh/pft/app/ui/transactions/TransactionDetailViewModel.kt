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
import dev.imagh.pft.ledger.ids.LoanId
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
 * @property refusal the string resource of a fixed message about a loan action core refused because the screen was
 *   stale (the loan is gone, the transaction is already linked, or it is not an expense), or null.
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
    @StringRes val refusal: Int? = null,
)

/**
 * One transaction's detail (slice C D10): its facts, items and history, and the things to do with it: Delete (with
 * Undo, offered by the screen it returns to), Mark verified, (through navigation) Edit and Split, and, for an expense,
 * the loan actions (F7a).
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
 * - **Loan actions (F7a).** [linkToLoan], [convertToEmi] and [unlinkFromLoan] go through `LoanLinks` (the only writer
 *   of a transaction's loan fields), each one audited update, and only when [TransactionDetail.loanActions] offers it
 *   (an income, a transfer leg or an already linked expense is ignored; Unlink of an unlinked one is core's no-op).
 *   The loan id is the picker's choice but is still untrusted text: core judges it. What core refuses because the
 *   screen is stale is **an answer, not a failure**: nothing is logged, and [TransactionDetailUiState.refusal] holds
 *   its fixed message (the loan is gone, "Unlink it from its loan first", "Only an expense can be linked to a loan");
 *   the screen then reads again.
 * - **Failures.** An unexpected exception leaves the screen as it was, sets [TransactionDetailUiState.failedAction]
 *   (a fixed message) and logs one enum-only `entity_action_failed kind=TRANSACTION` line; a cancellation is
 *   rethrown. No id, title, note or amount is ever logged or shown in an error.
 *
 * @param store reads the transaction and writes the two actions.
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
     * Makes the expense an EMI of loan [loanId] (untrusted text, judged by core), if it offers
     * [EntityAction.LINK_LOAN]; otherwise nothing happens. Main thread only.
     */
    fun linkToLoan(loanId: String) =
        perform(EntityAction.LINK_LOAN, { EntityAction.LINK_LOAN in it.loanActions }) { id ->
            store.link(id, LoanId(loanId))
            refresh()
        }

    /**
     * Marks the expense as converted into loan [loanId] (untrusted text, judged by core), if it offers
     * [EntityAction.CONVERT]; otherwise nothing happens. Main thread only.
     */
    fun convertToEmi(loanId: String) =
        perform(EntityAction.CONVERT, { EntityAction.CONVERT in it.loanActions }) { id ->
            store.convert(id, LoanId(loanId))
            refresh()
        }

    /**
     * Clears the transaction's loan link, an EMI's or a conversion's. Not gated by [TransactionDetail.loanActions]:
     * core's unlink of a transaction with no link writes nothing, so a stale or stray call is harmless.
     */
    fun unlinkFromLoan() =
        perform(EntityAction.UNLINK_LOAN) { id ->
            store.unlink(id)
            refresh()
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
        val zone = clock().zone
        val read = rawId?.let { store.read(it) }
        mutableState.update {
            if (read == null) {
                it.copy(
                    loaded = true,
                    notFound = true,
                    detail = null,
                    loanFact = null,
                    loanChoices = emptyList(),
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
                            DetailLoans(services.loanLinks, services.loans, services.loanOverview),
                        )
                    TransactionDetailViewModel(store, clock, rawId)
                }
            }
    }
}
