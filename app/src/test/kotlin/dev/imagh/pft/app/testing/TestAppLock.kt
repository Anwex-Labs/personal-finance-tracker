package dev.imagh.pft.app.testing

import dev.imagh.pft.app.security.AppLock
import dev.imagh.pft.app.security.AutoLockTimeout
import dev.imagh.pft.app.security.Availability

/**
 * A lock for a test that needs one to build the app but is not about locking: nothing registers it with a
 * lifecycle, so it never changes state, and its ticker stands still.
 */
fun testAppLock(): AppLock = AppLock({ Availability.AVAILABLE }, { 0L }, AutoLockTimeout.M1, onForegroundUnlocked = {})
