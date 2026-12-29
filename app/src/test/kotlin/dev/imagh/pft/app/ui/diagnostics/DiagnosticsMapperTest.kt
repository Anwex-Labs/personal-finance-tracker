package dev.imagh.pft.app.ui.diagnostics

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.imagh.pft.app.security.AutoLockTimeout
import dev.imagh.pft.app.security.Availability
import io.kotest.matchers.shouldBe
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * [DiagnosticsMapper] (slice H H2c, plan HD9): a snapshot put into the screen's groups, rows and words. Robolectric
 * only for the app's strings; the values are compared as the words a user would read.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DiagnosticsMapperTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val time = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneOffset.UTC)

    /** A row as read: its label, its value and whether it warns. */
    private data class Read(
        val label: String,
        val value: String,
        val warning: Boolean = false,
    )

    private fun read(row: DiagnosticsRow) =
        Read(context.getString(row.label), row.value.text(context.resources, time), row.warning)

    private fun sections(snapshot: DiagnosticsSnapshot): List<Pair<String, List<Read>>> =
        DiagnosticsMapper.groups(snapshot).map { group ->
            context.getString(group.title) to group.rows.map(::read)
        }

    private fun section(
        title: String,
        snapshot: DiagnosticsSnapshot,
    ): List<Read> = sections(snapshot).toMap()[title].orEmpty()

    private fun row(
        label: String,
        snapshot: DiagnosticsSnapshot,
    ): Read? = sections(snapshot).flatMap { it.second }.singleOrNull { it.label == label }

    private val healthy = HEALTHY_SNAPSHOT
    private val healthyRun = HEALTHY_RUN

    @Test
    fun `a healthy snapshot gives the mockup's groups, rows and words in order, with no warning`() {
        sections(healthy) shouldBe
            listOf(
                "App" to listOf(Read("Version", "0.1.0 (1)"), Read("Build", "release")),
                "Database" to
                    listOf(
                        Read("Schema", "11 (app) · 11 (file)"),
                        Read("Encryption", "SQLCipher 4.17.0"),
                        Read("SQLite", "3.51.3"),
                        Read("File size (without log)", "2.4 MB"),
                        Read("Safety copies", "2 · newest schema 10"),
                    ),
                "Records" to
                    listOf(
                        Read("Accounts", "6"),
                        Read("Categories", "24"),
                        Read("Tags", "9"),
                        Read("Transactions", "412"),
                        Read("Deleted transactions", "7"),
                        Read("Transaction lines", "431"),
                        Read("Budgets", "8"),
                        Read("Recurring rules", "11"),
                        Read("Recurring dates", "64"),
                        Read("Loans", "2"),
                        Read("Goals", "3"),
                        Read("Audit entries", "1,208"),
                        Read("Users", "1"),
                        Read("Devices", "5"),
                    ),
                "Integrity" to listOf(Read("Breakdown mismatches", "0")),
                "Last recurring check" to
                    listOf(
                        Read("Time", "14:32"),
                        Read("Added", "1"),
                        Read("Waiting", "0"),
                        Read("Blocked", "0"),
                        Read("Failed", "0"),
                        Read("Took", "38 ms"),
                    ),
                "Lock" to listOf(Read("Lock after", "1 minute"), Read("Screen lock", "Set up")),
            )
    }

    @Test
    fun `a debug build says debug`() {
        row("Build", healthy.copy(buildKind = BuildKind.DEBUG)) shouldBe Read("Build", "debug")
    }

    // --- Encryption: only true ever reads as encrypted

    @Test
    fun `an encrypted file with no cipher version reads Encrypted`() {
        listOf(null, "", "  ").forEach { version ->
            row("Encryption", healthy.copy(cipherVersion = version)) shouldBe Read("Encryption", "Encrypted")
        }
    }

    @Test
    fun `a plain file reads Not encrypted with a warning, whatever version the library names`() {
        listOf("4.17.0 community", null).forEach { version ->
            row("Encryption", healthy.copy(encrypted = false, cipherVersion = version)) shouldBe
                Read("Encryption", "Not encrypted", warning = true)
        }
    }

    @Test
    fun `a file that could not be read reads Unknown with a warning, never encrypted`() {
        listOf("4.17.0 community", null).forEach { version ->
            row("Encryption", healthy.copy(encrypted = null, cipherVersion = version)) shouldBe
                Read("Encryption", "Unknown", warning = true)
        }
    }

    // --- The other database values

    @Test
    fun `schema versions that differ warn and show both`() {
        row("Schema", healthy.copy(openSchemaVersion = 10)) shouldBe
            Read("Schema", "11 (app) · 10 (file)", warning = true)
    }

    @Test
    fun `the size is in millions of bytes with one decimal`() {
        mapOf(
            0L to "0.0 MB",
            1_000_000L to "1.0 MB",
            2_440_000L to "2.4 MB",
            1_234_500_001L to "1,234.5 MB",
        ).forEach { (bytes, words) ->
            row("File size (without log)", healthy.copy(databaseBytes = bytes))?.value shouldBe words
        }
    }

    @Test
    fun `no safety copy reads 0`() {
        row("Safety copies", healthy.copy(safetyCopies = 0, newestSafetyCopyVersion = null)) shouldBe
            Read("Safety copies", "0")
    }

    @Test
    fun `a newest copy of version 0 says its schema is unknown`() {
        row("Safety copies", healthy.copy(safetyCopies = 1, newestSafetyCopyVersion = 0)) shouldBe
            Read("Safety copies", "1 · newest schema unknown")
    }

    @Config(qualifiers = "de-rDE")
    @Test
    fun `numbers are written in the phone's locale`() {
        DiagnosticsValue.Count(1_208).text(context.resources, time) shouldBe "1.208"
        DiagnosticsValue.Megabytes(2_400_000).text(context.resources, time) shouldBe "2,4 MB"
    }

    @Test
    fun `one breakdown mismatch warns`() {
        section("Integrity", healthy.copy(breakdownMismatches = 1)) shouldBe
            listOf(Read("Breakdown mismatches", "1", warning = true))
    }

    // --- The last recurring check

    @Test
    fun `with no run yet the check is one row that says so`() {
        section("Last recurring check", healthy.copy(lastRun = null)) shouldBe
            listOf(Read("Time", "Not run since the app started"))
    }

    @Test
    fun `each count of a run sits on its own row, and only failed rules warn`() {
        val took = Duration.ofMillis(1_234)
        val run = healthyRun.copy(created = 4, pending = 5, blocked = 6, failedRules = 7, took = took)

        section("Last recurring check", healthy.copy(lastRun = run)) shouldBe
            listOf(
                Read("Time", "14:32"),
                Read("Added", "4"),
                Read("Waiting", "5"),
                Read("Blocked", "6"),
                Read("Failed", "7", warning = true),
                Read("Took", "1,234 ms"),
            )
    }

    @Test
    fun `a run that failed as a whole warns and shows none of its empty counts`() {
        val run = healthyRun.copy(created = 0, failed = true)

        section("Last recurring check", healthy.copy(lastRun = run)) shouldBe
            listOf(
                Read("Time", "14:32"),
                Read("Failed", "The check failed", warning = true),
                Read("Took", "38 ms"),
            )
    }

    @Test
    fun `a failed run whose clock could not be read has an unknown time`() {
        val run = healthyRun.copy(at = null, created = 0, failed = true)

        row("Time", healthy.copy(lastRun = run)) shouldBe Read("Time", "Unknown")
    }

    // --- Lock

    @Test
    fun `Lock after uses the words Settings uses`() {
        AutoLockTimeout.entries.associateWith { row("Lock after", healthy.copy(lockAfter = it))?.value } shouldBe
            mapOf(
                AutoLockTimeout.IMMEDIATELY to "Immediately",
                AutoLockTimeout.S30 to "30 seconds",
                AutoLockTimeout.M1 to "1 minute",
                AutoLockTimeout.M5 to "5 minutes",
                AutoLockTimeout.M15 to "15 minutes",
            )
    }

    @Test
    fun `a phone with no screen lock warns`() {
        row("Screen lock", healthy.copy(deviceCredential = Availability.UNAVAILABLE)) shouldBe
            Read("Screen lock", "Not set up", warning = true)
    }
}
