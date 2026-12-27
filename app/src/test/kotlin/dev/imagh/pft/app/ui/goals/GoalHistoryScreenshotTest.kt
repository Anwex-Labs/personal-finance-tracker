package dev.imagh.pft.app.ui.goals

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.captureRoboImage
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.goals.GoalFixtures.detailRead
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.app.ui.transactions.EntryFixtures
import dev.imagh.pft.app.ui.transactions.HistoryFixtures
import dev.imagh.pft.ledger.audit.AuditAction
import dev.imagh.pft.ledger.audit.AuditEntry
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * Golden screenshots of the goal detail's History section (slice G5d) on a tall xxhdpi screen with the committed
 * default scheme (dynamic colour off): a goal that was added, edited (name, target and date), archived and
 * unarchived, in light and at 200% text; and, in the dark, one whose target date was removed and that was then
 * deleted and restored. A new class of its own, so recording it touches no other golden (the
 * `GoalDetailScreenshotTest` goldens are built without audit rows and so draw no History). Fake data only; today is
 * 8 Dec 2026 and the moments read in UTC. `GoalHistoryFlowTest` carries correctness.
 *
 * Record with `./gradlew :app:recordRoborazziDebug --tests '*GoalHistoryScreenshotTest'`; verify runs as part of
 * `check`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h1300dp-notnight-xxhdpi")
class GoalHistoryScreenshotTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val contribution =
        EntryFixtures.transfer(title = null, amount = 8_000_00, occurredAt = Instant.parse("2026-12-05T06:00:00Z"))

    private fun row(
        id: String,
        at: String,
        action: AuditAction,
        vararg changes: Pair<String, Pair<String?, String?>>,
    ): AuditEntry = HistoryFixtures.entry(id, "${at}T06:00:00Z", "goal" to "g-1", action, *changes)

    /** Added with a date and an amount already saved, edited, archived and unarchived. */
    private val editedRows =
        listOf(
            row(
                "e1",
                "2026-11-01",
                AuditAction.CREATE,
                "name" to (null to "Rainy day"),
                "target_amount" to (null to "10000000"),
                "target_date" to (null to "2027-03-31"),
                "saved_before_tracking" to (null to "1000000"),
            ),
            row(
                "e2",
                "2026-11-20",
                AuditAction.UPDATE,
                "name" to ("Rainy day" to "Emergency fund"),
                "target_amount" to ("10000000" to "15000000"),
                "target_date" to ("2027-03-31" to "2027-06-30"),
            ),
            row("e3", "2026-12-01", AuditAction.ARCHIVE),
            row("e4", "2026-12-03", AuditAction.UNARCHIVE),
        )

    /** The target date cleared, then the goal deleted and restored. */
    private val removedRows =
        listOf(
            row("e1", "2026-11-20", AuditAction.UPDATE, "target_date" to ("2027-06-30" to null)),
            row("e2", "2026-12-01", AuditAction.DELETE),
            row("e3", "2026-12-03", AuditAction.RESTORE),
        )

    private fun shown(
        rows: List<AuditEntry>,
        by: LocalDate?,
    ): GoalDetailRead =
        detailRead(
            target = 150_000,
            saved = 18_000,
            before = 10_000,
            by = by,
            verifiedBps = 1_200,
            entries = listOf(contribution),
        ).copy(history = GoalHistoryRead(rows, HistoryFixtures.names))

    private val edited = shown(editedRows, LocalDate.of(2027, 6, 30))

    private fun capture(
        name: String,
        read: GoalDetailRead,
        fontScale: Float = 1f,
    ) {
        val state =
            GoalDetailUiState(
                loaded = true,
                zone = ZoneOffset.UTC,
                today = LocalDate.of(2026, 12, 8),
                read = read,
            )
        compose.setContent {
            val snackbars = remember { SnackbarHostState() }
            PftTheme(ThemePrefs(dynamicColor = false)) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                    Surface(Modifier.fillMaxSize().testTag("screen"), color = PftTheme.surfaces.canvas) {
                        GoalDetailScreen(state, GoalDetailActions({}, {}, {}, {}), snackbars)
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("screen").captureRoboImage("src/test/screenshots/$name.png")
    }

    @Test
    fun historyLight() = capture("goal-detail-history-light", edited)

    @Test
    @Config(qualifiers = "w393dp-h1100dp-night-xxhdpi")
    fun historyDark() = capture("goal-detail-history-dark", shown(removedRows, by = null))

    @Test
    @Config(qualifiers = "w393dp-h2200dp-notnight-xxhdpi")
    fun historyLargeTextLight() = capture("goal-detail-history-large-text-light", edited, fontScale = 2f)
}
