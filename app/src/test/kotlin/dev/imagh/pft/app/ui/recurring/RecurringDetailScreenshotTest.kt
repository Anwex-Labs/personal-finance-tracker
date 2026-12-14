package dev.imagh.pft.app.ui.recurring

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
import dev.imagh.pft.app.ui.recurring.RecurringDetailFixtures.occurrence
import dev.imagh.pft.app.ui.recurring.RecurringDetailFixtures.read
import dev.imagh.pft.app.ui.recurring.RecurringDetailFixtures.state
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.ledger.ids.TransactionId
import dev.imagh.pft.recurring.OccurrenceState
import dev.imagh.pft.recurring.ProblemState
import dev.imagh.pft.recurring.RuleKind
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.RuleStatus
import dev.imagh.pft.recurring.TemplateProblem
import dev.imagh.pft.recurring.TemplateRecord
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/**
 * Golden screenshots of the rule detail (slice E E4d) on a 393x1200dp xxhdpi screen with the committed default scheme
 * (dynamic colour off), tall enough for the whole page: an active rent with its next date and a waiting, a skipped, an
 * added and an added-then-deleted date (light and dark); a paused subscription (Resume, no next date); a rule that
 * needs attention (an archived account and a deleted tag); and the 200% layout. Fake data only.
 *
 * Record with `./gradlew :app:recordRoborazziDebug --tests '*RecurringDetailScreenshotTest'`; verify runs as part of
 * `check`. A new class of its own, so recording it touches no other golden.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h1200dp-notnight-xxhdpi")
class RecurringDetailScreenshotTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val rent = RecurringFixtures.rule("Rent", categoryId = "c-home")
    private val netflix =
        RecurringFixtures.rule(
            "Netflix",
            kind = RuleKind.SUBSCRIPTION,
            rupees = 649,
            mode = RuleMode.AUTO,
            status = RuleStatus.PAUSED,
            since = LocalDate.of(2026, 11, 3),
        )

    private val active =
        read(
            rent,
            recent =
                listOf(
                    occurrence(rent, "2026-12-01", OccurrenceState.PENDING),
                    occurrence(rent, "2026-11-01", OccurrenceState.SKIPPED),
                    occurrence(rent, "2026-10-01", OccurrenceState.CREATED, "t-added"),
                    occurrence(rent, "2026-09-01", OccurrenceState.CREATED, "t-gone"),
                ),
            live = setOf(TransactionId("t-added")),
        )
    private val paused =
        read(
            netflix,
            nextDue = null,
            recent = listOf(occurrence(netflix, "2026-11-01", OccurrenceState.CREATED, "t-nov")),
            live = setOf(TransactionId("t-nov")),
        )
    private val attention =
        read(
            rent,
            problems =
                setOf(
                    TemplateProblem(TemplateRecord.ACCOUNT, "a1", ProblemState.ARCHIVED),
                    TemplateProblem(TemplateRecord.TAG, "t1", ProblemState.DELETED),
                ),
        )

    private val actions =
        RecurringDetailActions(
            onBack = {},
            onEdit = {},
            onOpenTransaction = {},
            onOpenSheet = {},
            onAction = {},
            sheet = RecurringActions(openDue = {}, changeSheet = {}, dismissSheet = {}, confirm = {}, skip = {}),
        )

    private fun capture(
        name: String,
        shown: RecurringDetailRead,
        fontScale: Float = 1f,
    ) {
        compose.setContent {
            val snackbars = remember { SnackbarHostState() }
            PftTheme(ThemePrefs(dynamicColor = false)) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                    Surface(Modifier.fillMaxSize().testTag("screen"), color = PftTheme.surfaces.canvas) {
                        RecurringDetailScreen(state(shown), actions, snackbars)
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("screen").captureRoboImage("src/test/screenshots/$name.png")
    }

    @Test
    fun activeLight() = capture("recurring-detail-active-light", active)

    @Test
    @Config(qualifiers = "w393dp-h1200dp-night-xxhdpi")
    fun activeDark() = capture("recurring-detail-active-dark", active)

    @Test
    fun pausedLight() = capture("recurring-detail-paused-light", paused)

    @Test
    fun needsAttentionLight() = capture("recurring-detail-attention-light", attention)

    @Test
    @Config(qualifiers = "w393dp-h1700dp-notnight-xxhdpi")
    fun largeTextLight() = capture("recurring-detail-large-text-light", active, fontScale = 2f)
}
