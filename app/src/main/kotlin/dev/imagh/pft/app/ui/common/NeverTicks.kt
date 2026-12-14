package dev.imagh.pft.app.ui.common

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The run counter of a host with no foreground trigger (a preview, or a test that calls `catchUp` itself): it never
 * ticks, so nothing reloads on it. The default of the navigation host and of Home's ViewModel factory (plan ED14).
 */
internal val NEVER_TICKS: StateFlow<Int> = MutableStateFlow(0)
