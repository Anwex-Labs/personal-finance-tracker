package dev.imagh.pft.app.ui.diagnostics

import dev.imagh.pft.app.data.diagnostics.DiagnosticsCounts
import dev.imagh.pft.app.recurring.CatchUpRun
import dev.imagh.pft.app.security.AutoLockTimeout
import dev.imagh.pft.app.security.Availability
import java.time.Duration
import java.time.Instant

/** The recurring check of [HEALTHY_SNAPSHOT]: the mockup's numbers, ending at 14:32 UTC. */
internal val HEALTHY_RUN =
    CatchUpRun(
        at = Instant.parse("2026-12-28T14:32:59Z"),
        created = 1,
        pending = 0,
        blocked = 0,
        failedRules = 0,
        took = Duration.ofMillis(38),
    )

/** A snapshot with nothing wrong, holding the approved mockup's sample values (but five devices, not one). */
internal val HEALTHY_SNAPSHOT =
    DiagnosticsSnapshot(
        versionName = "0.1.0",
        versionCode = 1,
        buildKind = BuildKind.RELEASE,
        schemaVersion = 11,
        openSchemaVersion = 11,
        encrypted = true,
        cipherVersion = "4.17.0 community",
        sqliteVersion = "3.51.3",
        databaseBytes = 2_400_000,
        safetyCopies = 2,
        newestSafetyCopyVersion = 10,
        counts =
            DiagnosticsCounts(
                accounts = 6,
                categories = 24,
                tags = 9,
                transactions = 412,
                deletedTransactions = 7,
                transactionLines = 431,
                budgets = 8,
                recurringRules = 11,
                recurringDates = 64,
                loans = 2,
                goals = 3,
                auditEntries = 1_208,
                users = 1,
                devices = 5,
            ),
        breakdownMismatches = 0,
        lastRun = HEALTHY_RUN,
        lockAfter = AutoLockTimeout.M1,
        deviceCredential = Availability.AVAILABLE,
    )
