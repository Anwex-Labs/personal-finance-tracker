package dev.imagh.pft.app.security

/** What the app lock currently says about the app (plan HD2). Only [Unlocked] may show the app's content. */
sealed interface LockState {
    /**
     * Closed, waiting for a prompt. A new process starts here.
     *
     * @property lastResult how the last prompt ended, for a fixed message; null when no prompt has ended since the
     *   app was last locked.
     */
    data class Locked(
        val lastResult: AuthResult? = null,
    ) : LockState

    /** A prompt is showing. Still closed. */
    data object Authenticating : LockState

    /** The user has authenticated. */
    data object Unlocked : LockState

    /** The phone has no secure screen lock, so there is nothing to ask for. Closed. */
    data object Unavailable : LockState
}
