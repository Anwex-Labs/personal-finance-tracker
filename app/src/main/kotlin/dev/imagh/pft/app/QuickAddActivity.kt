package dev.imagh.pft.app

import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import dev.imagh.pft.R
import dev.imagh.pft.app.di.AppContainer
import dev.imagh.pft.app.ui.quickadd.QuickAddRoot
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.SyncWindowBackground

/**
 * Quick add (slice H plan HD17): adds a transaction without unlocking the app. It hosts the transaction form alone,
 * never the navigation host, so nothing leads from it into the app ([QuickAddRoot] says what it draws).
 *
 * - **It only ever locks.** At every start it locks the app before the process hears that it is in the foreground
 *   ([AppContainer.lockNow] in [onStart]), so an app left unlocked in the background is closed and the recurring
 *   catch-up does not run. The process's start is dispatched after `onStart` returns (lifecycle-process, API 29+),
 *   so anywhere in [onStart] works; a coroutine or an effect is too late.
 * - **The same database.** It asks [PftApplication.container], so it shares the app's one open and one lock.
 * - **Nothing is read from its intent**: any extras or data it is started with are ignored.
 * - **Private.** `FLAG_SECURE` is set before anything else, it does not show over the phone's own lock screen, and it
 *   is not exported. It has a task of its own, left out of recents (see the manifest).
 * - **After Save** it says "Saved" and closes; Back and Close close it.
 */
class QuickAddActivity : ComponentActivity() {
    private val container: AppContainer get() = (application as PftApplication).container

    override fun onCreate(savedInstanceState: Bundle?) {
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val container = container
        setContent {
            PftTheme {
                SyncWindowBackground(window)
                Surface(modifier = Modifier.fillMaxSize(), color = PftTheme.surfaces.canvas) {
                    QuickAddRoot(container, onSaved = ::closeSaved, onClose = ::finish)
                }
            }
        }
    }

    override fun onStart() {
        // Synchronous: the process lifecycle's start follows onStart and would run the catch-up of an unlock.
        container.lockNow()
        super.onStart()
    }

    /** A toast outlives the activity, so the message is still there once the screen has gone. */
    private fun closeSaved() {
        Toast.makeText(applicationContext, R.string.quick_add_saved, Toast.LENGTH_SHORT).show()
        finish()
    }
}
