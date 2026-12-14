package dev.imagh.pft.app.ui.recurring

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.captureRoboImage
import dev.imagh.pft.app.ui.HostedComposeRule
import dev.imagh.pft.app.ui.common.FieldError
import dev.imagh.pft.app.ui.common.FieldState
import dev.imagh.pft.app.ui.theme.PftTheme
import dev.imagh.pft.app.ui.theme.ThemePrefs
import dev.imagh.pft.app.ui.transactions.NameLookups
import dev.imagh.pft.ledger.category.CategoryColour
import dev.imagh.pft.ledger.ids.AccountId
import dev.imagh.pft.ledger.ids.CategoryId
import dev.imagh.pft.ledger.transaction.TransactionType
import dev.imagh.pft.recurring.RuleKind
import dev.imagh.pft.recurring.RuleMode
import dev.imagh.pft.recurring.schedule.Frequency
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/**
 * Golden screenshots of the recurring rule form (slice E E4c) on a 393x1700dp xxhdpi screen (tall enough for the
 * whole form, preview line included) with the committed default scheme (dynamic colour off): a new repeating rule in
 * light and dark, a new automatic subscription that ends after 12 times and falls due today, a new fortnightly
 * transfer with a past first date that ends on a date, a new rule with an error under several fields, an existing
 * rule being edited (its kind, type, repeats and first due as facts), and the new form at 200% text. Fake data only:
 * "Rent", "Netflix" and the amounts are made up.
 *
 * Record with `./gradlew :app:recordRoborazziDebug --tests '*RecurringEditScreenshotTest'`; verify runs as part of
 * `check`. A new class of its own, so recording it touches no other golden. `RecurringEditScreenTest` carries
 * correctness.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h1700dp-xxhdpi")
class RecurringEditScreenshotTest {
    @get:Rule
    val compose = HostedComposeRule()

    private val today = RecurringFixtures.today
    private val hdfc = AccountId("a1")
    private val sbi = AccountId("a2")
    private val home = CategoryId("c-home")

    private val names =
        NameLookups(
            accounts = mapOf(hdfc to "HDFC", sbi to "SBI"),
            categories = mapOf(home to RecurringFixtures.category("c-home", "Home", CategoryColour.AMBER, "sym:home")),
            tags = emptyMap(),
        )

    private val loaded = RecurringEditUiState(loaded = true, today = today, startsOn = today, names = names)

    private val create =
        loaded.copy(
            name = FieldState("Rent"),
            amount = FieldState("25,000"),
            accountId = hdfc,
            categoryId = home,
            startsOn = LocalDate.of(2027, 1, 5),
        )

    private val subscription =
        loaded.copy(
            kind = RuleKind.SUBSCRIPTION,
            name = FieldState("Netflix"),
            amount = FieldState("649"),
            accountId = hdfc,
            mode = RuleMode.AUTO,
            ends = RecurringEnds.AFTER_COUNT,
            count = FieldState("12"),
        )

    private val transfer =
        loaded.copy(
            type = TransactionType.TRANSFER,
            name = FieldState("Savings sweep"),
            amount = FieldState("10,000"),
            accountId = hdfc,
            toAccountId = sbi,
            every = FieldState("2"),
            frequency = Frequency.WEEKLY,
            startsOn = LocalDate.of(2026, 10, 20),
            ends = RecurringEnds.ON_DATE,
            endsOn = LocalDate.of(2027, 10, 20),
        )

    private val errors =
        loaded.copy(
            name = FieldState("", FieldError.Required),
            amount = FieldState("12.345", FieldError.InvalidAmount),
            accountError = FieldError.Required,
            every = FieldState("100", FieldError.OutOfRange(1, 99)),
            startsError = FieldError.StartTooOld(366),
            saveFailed = true,
        )

    private val edit =
        loaded.copy(
            editing = true,
            name = FieldState("Rent"),
            amount = FieldState("25,000.00"),
            accountId = hdfc,
            categoryId = home,
            startsOn = LocalDate.of(2026, 12, 1),
            ends = RecurringEnds.AFTER_COUNT,
            count = FieldState("12"),
        )

    private fun capture(
        name: String,
        state: RecurringEditUiState,
        fontScale: Float = 1f,
    ) {
        compose.setContent {
            PftTheme(ThemePrefs(dynamicColor = false)) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                    Surface(Modifier.fillMaxSize().testTag("screen"), color = PftTheme.surfaces.canvas) {
                        RecurringEditScreen(state, RecurringEditActions(onChange = {}, save = {}), onBack = {})
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("screen").captureRoboImage("src/test/screenshots/$name.png")
    }

    @Test
    @Config(qualifiers = "+notnight")
    fun createLight() = capture("recurring-edit-create-light", create)

    @Test
    @Config(qualifiers = "+night")
    fun createDark() = capture("recurring-edit-create-dark", create)

    @Test
    @Config(qualifiers = "+notnight")
    fun subscriptionLight() = capture("recurring-edit-subscription-light", subscription)

    @Test
    @Config(qualifiers = "+notnight")
    fun transferLight() = capture("recurring-edit-transfer-light", transfer)

    @Test
    @Config(qualifiers = "+notnight")
    fun errorsLight() = capture("recurring-edit-errors-light", errors)

    @Test
    @Config(qualifiers = "+notnight")
    fun editLight() = capture("recurring-edit-edit-light", edit)

    @Test
    @Config(qualifiers = "w393dp-h2900dp-notnight-xxhdpi")
    fun createLargeTextLight() = capture("recurring-edit-create-large-text-light", create, fontScale = 2f)
}
