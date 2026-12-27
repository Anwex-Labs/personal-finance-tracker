package dev.imagh.pft.app.ui.goals

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.captureRoboImage
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.common.HeaderTags
import dev.imagh.pft.app.ui.goals.GoalFixtures.detailRead
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.app.ui.transactions.EntryFixtures
import dev.imagh.pft.ledger.query.LedgerEntry
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.ledger.transaction.TxnState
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
 * Golden screenshots of the goal detail (slice G5c) on a 393x851dp xxhdpi screen with the committed default scheme
 * (dynamic colour off): a goal being saved for, with its pace, note and three contributions (a transfer, an unverified
 * expense, last year's income); a reached goal in the dark (green hero and full meter); an archived goal whose date has
 * passed, in the dark; a goal with nothing yet and a long name; the collapsed header over the earlier contributions;
 * and the first at 200% text. Fake data only.
 *
 * Record with `./gradlew :app:recordRoborazziDebug --tests '*GoalDetailScreenshotTest'`; verify runs as part of
 * `check`. A new class of its own, so recording it touches no other golden.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xxhdpi")
class GoalDetailScreenshotTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val transfer = EntryFixtures.transfer(title = null, amount = 8_000_00, occurredAt = day("2026-12-05"))
    private val sip =
        EntryFixtures.single(
            EntryFixtures.txn(
                id = "t-sip",
                amount = 4_000_00,
                title = "Index fund SIP",
                state = TxnState.UNVERIFIED,
                occurredAt = day("2026-12-03"),
            ),
            EntryFixtures.line(txn = "t-sip", amount = 4_000_00),
        )
    private val gift =
        EntryFixtures.single(
            EntryFixtures.txn(
                id = "t-gift",
                type = TransactionType.INCOME,
                amount = 3_000_00,
                title = "Gift from parents",
                occurredAt = day("2025-11-14"),
            ),
            EntryFixtures.line(txn = "t-gift", amount = 3_000_00, category = EntryFixtures.salary),
        )
    private val entries: List<LedgerEntry> = listOf(transfer, sip, gift)

    private val saving =
        detailRead(
            saved = 55_000,
            before = 40_000,
            unverified = 4_000,
            by = LocalDate.of(2027, 3, 31),
            verifiedBps = 5_100,
            unverifiedBps = 400,
            perMonth = 11_250,
            entries = entries,
        )

    private fun day(date: String) = Instant.parse("${date}T06:00:00Z")

    private fun capture(
        name: String,
        read: GoalDetailRead,
        fontScale: Float = 1f,
        scrolled: Boolean = false,
    ) {
        val state =
            GoalDetailUiState(
                loaded = true,
                zone = ZoneOffset.UTC,
                today = LocalDate.of(2026, 12, 8),
                read = read,
            )
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                    Surface(Modifier.fillMaxSize().testTag("screen"), color = PftTheme.surfaces.canvas) {
                        GoalDetailScreen(state, GoalDetailActions({}, {}, {}, {}), SnackbarHostState())
                    }
                }
            }
        }
        compose.waitForIdle()
        if (scrolled) {
            // From the middle of the list: its lower edge is under the Edit bar, where a swipe would not scroll it.
            repeat(2) {
                compose.onNodeWithTag(HeaderTags.LIST).performTouchInput { swipeUp(startY = centerY, endY = top) }
                compose.waitForIdle()
            }
        }
        compose.onNodeWithTag("screen").captureRoboImage("src/test/screenshots/$name.png")
    }

    @Test
    @Config(qualifiers = "+notnight")
    fun goalDetailLight() = capture("goal-detail-light", saving)

    @Test
    @Config(qualifiers = "+night")
    fun goalDetailReachedDark() =
        capture(
            "goal-detail-reached-dark",
            detailRead(
                name = "New laptop",
                target = 80_000,
                saved = 85_000,
                verifiedBps = 10_000,
                reached = true,
                entries = listOf(transfer),
            ),
        )

    @Test
    @Config(qualifiers = "+night")
    fun goalDetailArchivedPassedDark() =
        capture(
            "goal-detail-archived-passed-dark",
            detailRead(
                name = "Goa trip",
                target = 60_000,
                saved = 18_000,
                by = LocalDate.of(2026, 10, 2),
                verifiedBps = 3_000,
                targetPassed = true,
                archived = true,
                entries = listOf(transfer),
            ),
        )

    @Test
    @Config(qualifiers = "+notnight")
    fun goalDetailEmptyLongNameLight() =
        capture(
            "goal-detail-empty-long-name-light",
            detailRead(
                name = "Down payment for the house by the lake near Grandma",
                target = 30_000,
                saved = 0,
                verifiedBps = 0,
            ),
        )

    @Test
    @Config(qualifiers = "w393dp-h600dp-notnight-xxhdpi")
    fun goalDetailScrolledEarlierLight() =
        capture("goal-detail-scrolled-earlier-light", saving.withEarlier(), scrolled = true)

    @Test
    @Config(qualifiers = "+notnight")
    fun goalDetailLargeTextLight() = capture("goal-detail-large-text-light", saving, fontScale = 2f)

    /** This read with two contributions more than are listed. */
    private fun GoalDetailRead.withEarlier() = copy(detail = detail.copy(contributionCount = contributions.size + 2))
}
