package dev.imagh.pft.app.ui.diagnostics

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * The diagnostics screen's state (slice H, plan HD9): reads once when it is made and again on [refresh]. It only
 * reads, and nothing about a failed read is kept or logged (SEC-5).
 *
 * @param read one read of everything the screen shows, `DiagnosticsReads.read` in the app. It is called on the main
 *   thread, where the app lock wants to be asked, and its result is published there.
 */
class DiagnosticsViewModel(
    private val read: suspend () -> DiagnosticsSnapshot,
) : ViewModel() {
    private val mutableState = MutableStateFlow<DiagnosticsUiState>(DiagnosticsUiState.Loading)

    /** [DiagnosticsUiState.Loading] until the first read ends; what a later read replaces stays until it ends. */
    val state: StateFlow<DiagnosticsUiState> = mutableState.asStateFlow()

    private var reading: Job? = null

    init {
        refresh()
    }

    /**
     * Reads again. A read still running is given up, and its result is never shown, however late it ends. Call it on
     * the main thread.
     */
    fun refresh() {
        reading?.cancel()
        reading =
            viewModelScope.launch {
                val next = diagnosticsState(read)
                // A read that finished in spite of being cancelled must not replace a newer one's answer.
                ensureActive()
                mutableState.value = next
            }
    }

    /** How a screen builds the ViewModel (there is no DI framework). */
    companion object {
        /** A factory over the open app's [reads]. */
        fun factory(reads: DiagnosticsReads): ViewModelProvider.Factory =
            viewModelFactory { initializer { DiagnosticsViewModel(reads::read) } }
    }
}

/**
 * One [read] as what the screen shows. A read that throws is [DiagnosticsUiState.Failed]; a cancellation and an
 * `Error` are passed on.
 */
internal suspend fun diagnosticsState(read: suspend () -> DiagnosticsSnapshot): DiagnosticsUiState =
    try {
        DiagnosticsUiState.Shown(DiagnosticsMapper.groups(read()))
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        // The exception is dropped on purpose: its words may name a file or a value, and the screen says only that
        // the read failed.
        DiagnosticsUiState.Failed
    }
