import java.security.KeyStore

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.roborazzi)
    id("pft.lint")
}

kotlin {
    jvmToolchain(17)
}

// Release signing (plan 2026-12-26 slice H, HD11) happens only on request, `-Ppft.signRelease=true`,
// because `check` builds assembleRelease (verifyReleaseShrink below) and must work without the key.
// Without the request no signing value is read and the release APK stays unsigned, so it cannot be
// installed. With it, any gap stops configuration (fail closed).
// Only the command line can request it: persisted, it would make every build sign, `check` included.
val releaseSigningRequested = gradle.startParameter.projectProperties["pft.signRelease"] == "true"
require(releaseSigningRequested || providers.gradleProperty("pft.signRelease").orNull != "true") {
    "Release signing: pass -Ppft.signRelease=true on the command line only, " +
        "not from a properties file or ORG_GRADLE_PROJECT_ variable"
}

// The environment first, then a Gradle property of the same name, so ~/.gradle/gradle.properties
// works (docs/TECHNICAL.md §3). An empty value counts as missing.
fun releaseSigningValue(name: String): String? =
    providers.environmentVariable(name).orNull?.takeIf { it.isNotEmpty() }
        ?: providers.gradleProperty(name).orNull?.takeIf { it.isNotEmpty() }

android {
    // Permanent: changing the applicationId (or the release signing key) installs as a new app
    // with an empty database. See plan 2026-10-28-m1a-core-ledger.md §12, Q4.
    namespace = "dev.imagh.pft"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.imagh.pft"
        minSdk = 33
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        // Instrumented tests (src/androidTest) run on the pft35 emulator, only for what the JVM
        // cannot provide: the Android Keystore and SQLCipher's native library (plan §3.2 #14).
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // The app is English only, so drop the libraries' translated strings (plan 2026-12-26 slice H,
        // HD13; §12 Q7). This also applies to debug. Number and date formatting follow the phone's
        // locale through the OS, not through these resources.
        resourceConfigurations += "en"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // Failure messages name the variables only, never a value or the keystore path (CLAUDE.md Rule C).
    signingConfigs {
        if (releaseSigningRequested) {
            // The configuration cache would store the passwords, so refuse it before reading them.
            require(!gradle.startParameter.isConfigurationCacheRequested) {
                "Release signing: run with --no-configuration-cache"
            }
            val pathName = "ANDROID_KEYSTORE_PATH"
            val storePasswordName = "ANDROID_KEYSTORE_PASSWORD"
            val aliasName = "ANDROID_KEY_ALIAS"
            val keyPasswordName = "ANDROID_KEY_PASSWORD"
            val names = listOf(pathName, storePasswordName, aliasName, keyPasswordName)
            val values = names.associateWith { releaseSigningValue(it) }
            val missing = names.filter { values[it] == null }
            require(missing.isEmpty()) {
                "Release signing needs ${names.joinToString()}; missing: ${missing.joinToString()}"
            }
            // java.io.File, not Gradle's file(): file() echoes a value it cannot convert (a URL, say).
            // A relative path is resolved against app/; `~` is not expanded.
            val keystore = projectDir.resolve(values.getValue(pathName)!!)
            require(keystore.isFile) { "Release signing: keystore file not found (check $pathName)" }
            // Open the key here: AGP's error for a bad value prints the keystore path and the alias.
            // No cause is chained, for the same reason.
            val keyOpens =
                runCatching {
                    val store = KeyStore.getInstance(keystore, values.getValue(storePasswordName)!!.toCharArray())
                    val alias = values.getValue(aliasName)!!
                    val keyPassword = values.getValue(keyPasswordName)!!.toCharArray()
                    store.isKeyEntry(alias) && store.getKey(alias, keyPassword) != null
                }.getOrDefault(false)
            require(keyOpens) {
                "Release signing: cannot open the key (check $storePasswordName, $aliasName, $keyPasswordName)"
            }
            create("release") {
                storeFile = keystore
                storePassword = values[storePasswordName]
                keyAlias = values[aliasName]
                keyPassword = values[keyPasswordName]
            }
        }
    }

    buildTypes {
        release {
            // R8 shrinks, optimises and obfuscates the release build, which also drops sample and
            // preview code nothing references (owner decision 2026-10-30). Signed only on request
            // (signingConfigs above); otherwise it has no signingConfig, on purpose.
            if (releaseSigningRequested) signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            // Both phones the app is installed on (Galaxy S24, Pixel 9a) are arm64-v8a, so release
            // ships only those native libraries (plan 2026-12-26 slice H, HD13; §12 Q7). A phone with
            // another ABI cannot install it. Debug keeps every ABI, so emulators and the instrumented
            // tests are unaffected.
            ndk.abiFilters += "arm64-v8a"
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    buildFeatures {
        compose = true
    }

    lint {
        abortOnError = true
        // Upgrades are deliberate (docs/TECHNICAL.md §7.1), so "newer version available" is noise.
        disable += setOf("AndroidGradlePluginVersion", "GradleDependency", "NewerVersionAvailable")
    }

    sourceSets {
        // MigrationTestHelper reads the exported schemas (app/schemas/<db class>/<version>.json) as
        // assets, and Robolectric serves the tested variant's merged assets. They go into the debug
        // build only (a few KB of table definitions, no data) so the release APK does not carry
        // them; for that reason MigrationTest lives in src/testDebug.
        getByName("debug").assets.srcDir("$projectDir/schemas")
        // The instrumented EncryptedMigrationTest reads the exported v1 schema from the test APK's
        // assets to build an old encrypted database (the test APK is never shipped).
        getByName("androidTest").assets.srcDir("$projectDir/schemas")
    }

    testOptions {
        unitTests {
            // Robolectric needs the merged manifest and resources.
            isIncludeAndroidResources = true
            // Jupiter for plain JVM tests; Robolectric's JUnit 4 tests run on the Vintage engine.
            all {
                it.useJUnitPlatform()
                // A fresh JVM every 20 classes: Robolectric state (looper threads) accumulating in one
                // JVM wedges Compose tests with AppNotIdleException (docs/learnings/DIGEST.md).
                it.forkEvery = 20
            }
        }
    }
}

// Room exports one JSON schema per database version. They are committed: the migration tests
// replay them and a reviewer sees every schema change as a diff (docs/TECHNICAL.md §6).
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

// Screenshot goldens are committed and verified by `check` (roborazzi.test.verify=true in
// gradle.properties). Re-record deliberately with `./gradlew :app:recordRoborazziDebug`.
roborazzi {
    outputDir.set(layout.projectDirectory.dir("src/test/screenshots"))
}

dependencies {
    implementation(project(":core:money"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    implementation(libs.androidx.activity.compose)
    // Navigation host and ViewModel/StateFlow plumbing (A5). Coroutines are declared, not bumped.
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.kotlinx.coroutines.android)

    // Business logic and the repository interfaces this module implements (CLAUDE.md §3.1).
    implementation(project(":core:ledger"))
    // Budgets: the models, services and repository interfaces this module persists with Room (slice D3).
    implementation(project(":core:budget"))
    // Recurring rules and subscriptions: the models, services and repository interfaces persisted with Room (E3).
    implementation(project(":core:recurring"))
    implementation(libs.room.runtime)
    // Encrypts pft.db (SEC-1); loaded by DatabaseFactory, keyed by DbKeyManager.
    implementation(libs.sqlcipher.android)
    ksp(libs.room.compiler)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.junit.vintage.engine)
    testImplementation(libs.junit4)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.compose.ui.test.junit4)
    // The in-memory fakes, TestClock and Kotest assertions that core publishes once (plan §3.2 #14).
    testImplementation(testFixtures(project(":core:ledger")))
    testImplementation(libs.room.testing)
    // Room entities for the shared-block tests (a throwaway database, never shipped).
    kspTest(libs.room.compiler)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.roborazzi.junit.rule)

    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.junit4)
}

// Guard for the release R8 switch (owner decision 2026-10-30, plan 2026-10-28 H3). Preview and
// sample code (TokenSheet and friends) must not ship in the release APK, and R8 must keep the
// launcher activity. It reads R8's mapping.txt, so it fails fast if minification is switched off
// or a keep rule drops MainActivity. Wired into `check`, so the pre-push hook catches R8 errors
// long before a release is cut.
//
// mapping.txt also lists classes R8 merged or inlined, with the target `R8$$REMOVED$$CLASS$$N`.
// They are not in the APK, so they count as removed, never as kept.
val verifyReleaseShrink by tasks.registering {
    group = "verification"
    description = "Asserts the release R8 mapping keeps MainActivity and drops preview-only code."
    dependsOn("assembleRelease")
    val mappingFile = layout.buildDirectory.file("outputs/mapping/release/mapping.txt")
    val preShrinkClasses = layout.buildDirectory.dir("tmp/kotlin-classes/release")
    // Kept, and unobfuscated, so each must map to its own name. MainActivity: the manifest names it.
    // PftDatabase_Impl: Room's generated database is created by name through reflection
    // (Room.getGeneratedImplementation); room-runtime's consumer rule keeps it and its constructor,
    // and nothing in this module references it statically (the app reaches the database through
    // AppContainer, and Room instantiates the generated class by name), so only that rule stops R8
    // removing it.
    // SQLiteConnection: libsqlcipher.so registers its natives on it by name through JNI, which R8
    // cannot see, so it survives only because of the SQLCipher keep rules (the AAR's own and
    // proguard-rules.pro).
    val mustBeKept =
        listOf(
            "dev.imagh.pft.app.MainActivity",
            "dev.imagh.pft.app.data.PftDatabase_Impl",
            "net.zetetic.database.sqlcipher.SQLiteConnection",
        )
    // Compiled names (look them up in build/tmp/kotlin-classes/release if a file is renamed):
    // TokenSheetKt holds the @PreviewLightDark TokenSheetPreview; the rest is the token sheet.
    // HeaderSamplesKt holds DS4's fake-data header samples and their @PreviewLightDark previews.
    // DS3 adds CategoryGlyphSamplesKt (the symbol grid, the source samples and the preview).
    // DS5 adds one *SamplesKt per component (GroupedSectionSamplesKt, MoneyTextSamplesKt, ...) holding
    // its fake-data samples and previews. DS6b adds PaletteSamplesKt (the four-palette swatch page).
    // A5d adds FormSamplesKt (the live form sample and its preview).
    // B2a adds EntityListSamplesKt (the entity list samples and their previews).
    // B5b adds TagsSamplesKt (the tags list sample and the fake tags) and TagPickerSamplesKt.
    // K5 adds TransactionRowSamplesKt (the row and day-group samples and their previews).
    // K6 adds HomeSamplesKt (the balance card and quick action samples and their previews).
    // D4a adds ProgressMeterSamplesKt (the budget-style meter rows and their preview).
    // Each prefix must match a class before shrinking, or the entry is stale and proves nothing.
    val mustBeRemoved =
        listOf(
            "dev.imagh.pft.app.ui.theme.TokenSheet",
            "dev.imagh.pft.app.ui.theme.ComposableSingletons\$TokenSheet",
            "dev.imagh.pft.app.ui.common.HeaderSamples",
            "dev.imagh.pft.app.ui.common.ComposableSingletons\$HeaderSamples",
            "dev.imagh.pft.app.ui.common.EmptyStateSamples",
            "dev.imagh.pft.app.ui.common.ComposableSingletons\$EmptyStateSamples",
            "dev.imagh.pft.app.ui.common.GroupedSectionSamples",
            "dev.imagh.pft.app.ui.common.ComposableSingletons\$GroupedSectionSamples",
            "dev.imagh.pft.app.ui.common.MoneyTextSamples",
            "dev.imagh.pft.app.ui.common.ComposableSingletons\$MoneyTextSamples",
            "dev.imagh.pft.app.ui.common.StatusChipSamples",
            "dev.imagh.pft.app.ui.common.ComposableSingletons\$StatusChipSamples",
            "dev.imagh.pft.app.ui.common.CategoryGlyphSamples",
            "dev.imagh.pft.app.ui.common.ComposableSingletons\$CategoryGlyphSamples",
            "dev.imagh.pft.app.ui.theme.PaletteSamples",
            "dev.imagh.pft.app.ui.theme.ComposableSingletons\$PaletteSamples",
            "dev.imagh.pft.app.ui.common.FormSamples",
            "dev.imagh.pft.app.ui.common.ComposableSingletons\$FormSamples",
            "dev.imagh.pft.app.ui.common.EntityListSamples",
            "dev.imagh.pft.app.ui.common.ComposableSingletons\$EntityListSamples",
            "dev.imagh.pft.app.ui.categories.CategoriesSamples",
            "dev.imagh.pft.app.ui.categories.ComposableSingletons\$CategoriesSamples",
            "dev.imagh.pft.app.ui.common.AccountPickerSamples",
            "dev.imagh.pft.app.ui.common.ComposableSingletons\$AccountPickerSamples",
            "dev.imagh.pft.app.ui.common.CategoryPickerSamples",
            "dev.imagh.pft.app.ui.common.ComposableSingletons\$CategoryPickerSamples",
            "dev.imagh.pft.app.ui.common.TagPickerSamples",
            "dev.imagh.pft.app.ui.common.ComposableSingletons\$TagPickerSamples",
            "dev.imagh.pft.app.ui.tags.TagsSamples",
            "dev.imagh.pft.app.ui.tags.ComposableSingletons\$TagsSamples",
            "dev.imagh.pft.app.ui.common.TransactionRowSamples",
            "dev.imagh.pft.app.ui.common.ComposableSingletons\$TransactionRowSamples",
            "dev.imagh.pft.app.ui.home.HomeSamples",
            "dev.imagh.pft.app.ui.home.ComposableSingletons\$HomeSamples",
            "dev.imagh.pft.app.ui.common.ProgressMeterSamples",
            "dev.imagh.pft.app.ui.common.ComposableSingletons\$ProgressMeterSamples",
        )
    doLast {
        val classesDir = preShrinkClasses.get().asFile
        val compiled =
            classesDir
                .walkTopDown()
                .filter { it.isFile && it.extension == "class" }
                .map {
                    it
                        .relativeTo(classesDir)
                        .path
                        .removeSuffix(".class")
                        .replace('/', '.')
                }.toList()
        mustBeRemoved.forEach { prefix ->
            check(compiled.any { it.startsWith(prefix) }) {
                "stale guard entry: $prefix matches no compiled class, update mustBeRemoved"
            }
        }

        val file = mappingFile.get().asFile
        check(file.exists()) {
            "No R8 mapping at $file: release minification is off (buildTypes.release.isMinifyEnabled)."
        }
        // Class entries are the unindented lines: "<original name> -> <target name>:".
        val targets =
            file
                .readLines()
                .filter { !it.startsWith("#") && !it.startsWith(" ") && it.contains(" -> ") }
                .associate { it.substringBefore(" -> ") to it.substringAfter(" -> ").removeSuffix(":") }
        val shipped = targets.filterValues { !it.startsWith("R8\$\$REMOVED\$\$CLASS\$\$") }
        val notKept = mustBeKept.filter { shipped[it] != it }
        val leaked = shipped.keys.filter { name -> mustBeRemoved.any { name.startsWith(it) } }
        check(notKept.isEmpty()) { "R8 removed or renamed classes that must be kept as they are: $notKept" }
        check(leaked.isEmpty()) { "Preview/sample code survived into the release build: $leaked" }
    }
}

tasks.named("check") { dependsOn(verifyReleaseShrink) }
