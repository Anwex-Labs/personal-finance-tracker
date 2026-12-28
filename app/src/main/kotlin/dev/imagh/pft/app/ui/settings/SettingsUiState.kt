package dev.imagh.pft.app.ui.settings

import dev.imagh.pft.app.security.AutoLockTimeout

/**
 * What the Settings screen shows of "Lock after".
 *
 * @property lockAfter the saved choice; null until it has been read, so the screen never shows a guess.
 * @property saving true while a new choice is being written; another choice is ignored until it ends.
 * @property saveFailed the last choice could not be saved: show the fixed message. The next choice clears it.
 */
data class SettingsUiState(
    val lockAfter: AutoLockTimeout? = null,
    val saving: Boolean = false,
    val saveFailed: Boolean = false,
)
