package dev.imagh.pft.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.imagh.pft.app.log.EntityKind
import dev.imagh.pft.app.security.AppLock
import dev.imagh.pft.app.security.AutoLockTimeout
import dev.imagh.pft.app.ui.common.SaveOutcome
import dev.imagh.pft.app.ui.common.launchSave
import dev.imagh.pft.ledger.settings.SettingsService
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The Settings screen's "Lock after" (plan HD6, HD7): reads the stored choice and saves a new one. A choice is
 * written through [SettingsService], so it is audited and attributed, and the running lock is told **only after**
 * the write succeeded, so the lock never runs on a value that was not saved.
 *
 * The stored value is untrusted and read through [AutoLockTimeout.parse]: unset is 1 minute, anything unrecognised
 * is Immediately. A read that fails is not caught, the same fail-closed stance as `MoreViewModel`.
 *
 * @param settings the audited settings store.
 * @param lock the process's app lock, told each choice once it is saved.
 */
class SettingsViewModel(
    private val settings: SettingsService,
    private val lock: AppLock,
) : ViewModel() {
    private val mutableState = MutableStateFlow(SettingsUiState())

    /** The screen's state; [SettingsUiState.lockAfter] is null until the stored choice has been read. */
    val state: StateFlow<SettingsUiState> = mutableState.asStateFlow()

    init {
        viewModelScope.launch {
            val stored = settings.get(AutoLockTimeout.SETTING_KEY)
            mutableState.value = SettingsUiState(lockAfter = AutoLockTimeout.parse(stored))
        }
    }

    /**
     * The user picked [option] for "Lock after". Call it on the main thread.
     *
     * - Ignored until the stored choice has been read, and while an earlier choice is still being saved, so two
     *   writes can never leave the lock on a different value from the stored one.
     * - Picking the choice already shown writes nothing (it only clears an earlier failure message).
     * - A failed write sets [SettingsUiState.saveFailed], logs `entity_save_failed` and leaves the shown choice and
     *   the lock as they were.
     * - Once started, the write and the lock update finish even if the screen is left.
     */
    fun onLockAfterChosen(option: AutoLockTimeout) {
        val shown = mutableState.value
        when {
            shown.lockAfter == null || shown.saving -> Unit
            option == shown.lockAfter -> mutableState.update { it.copy(saveFailed = false) }
            else -> save(option)
        }
    }

    private fun save(option: AutoLockTimeout) {
        mutableState.update { it.copy(saving = true, saveFailed = false) }
        viewModelScope.launchSave(
            kind = EntityKind.SETTING,
            onOutcome = { outcome ->
                mutableState.update {
                    if (outcome == SaveOutcome.SAVED) {
                        SettingsUiState(lockAfter = option)
                    } else {
                        it.copy(saving = false, saveFailed = true)
                    }
                }
            },
        ) {
            // One step for cancellation: leaving the screen between the commit and the lock update would leave
            // the lock on the old value until the next process.
            withContext(NonCancellable) {
                settings.set(AutoLockTimeout.SETTING_KEY, AutoLockTimeout.format(option))
                lock.setTimeout(option)
            }
        }
    }

    /** How a screen builds the ViewModel (there is no DI framework). */
    companion object {
        /** A factory over the audited [settings] and the process's [lock]. */
        fun factory(
            settings: SettingsService,
            lock: AppLock,
        ): ViewModelProvider.Factory = viewModelFactory { initializer { SettingsViewModel(settings, lock) } }
    }
}
