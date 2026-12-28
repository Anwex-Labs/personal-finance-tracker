package dev.imagh.pft.app

import android.content.pm.ApplicationInfo
import android.content.pm.ComponentInfo
import android.content.pm.PackageManager
import android.view.WindowManager
import androidx.test.core.app.ApplicationProvider
import dev.imagh.pft.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.w3c.dom.Element
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.util.Properties
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Pins the security posture of the merged manifest (SEC-2, SEC-3, SEC-6, plan §8): no backup, no permission but
 * USE_BIOMETRIC (the app lock's prompt, slice H plan HD3), nothing exported except the launcher, and FLAG_SECURE
 * on the single activity. Runs against the real merged manifest through Robolectric (JUnit 4 runner, executed on
 * the JUnit Vintage engine).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ManifestHardeningTest {
    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val packageName = context.packageName

    /** The merged manifest that AGP records for local tests (the variant under test). */
    private fun mergedManifest(): org.w3c.dom.Document {
        val config =
            Properties().apply {
                val resource = "com/android/tools/test_config.properties"
                checkNotNull(ManifestHardeningTest::class.java.classLoader?.getResourceAsStream(resource)) {
                    "AGP test_config.properties missing; is isIncludeAndroidResources enabled?"
                }.use { load(it) }
            }
        return DocumentBuilderFactory
            .newInstance()
            .apply { isNamespaceAware = true }
            .newDocumentBuilder()
            .parse(File(config.getProperty("android_merged_manifest")))
    }

    /**
     * Reads an `android:` attribute of `<application>` from the merged manifest. Robolectric's
     * ApplicationInfo does not expose `dataExtractionRules`.
     */
    private fun mergedManifestApplicationAttribute(name: String): String {
        val application = mergedManifest().getElementsByTagName("application").item(0) as Element
        return application.getAttributeNS(ANDROID_NS, name)
    }

    /** The `android:name` of every `<meta-data>` in the merged manifest, wherever it sits. */
    private fun mergedManifestMetaDataNames(): List<String> {
        val nodes = mergedManifest().getElementsByTagName("meta-data")
        return (0 until nodes.length).map { (nodes.item(it) as Element).getAttributeNS(ANDROID_NS, "name") }
    }

    @Test
    fun `backup is disabled`() {
        val flags = context.applicationInfo.flags
        assertEquals("allowBackup must be off", 0, flags and ApplicationInfo.FLAG_ALLOW_BACKUP)
    }

    @Test
    fun `data extraction rules exclude every domain from cloud backup and device transfer`() {
        assertEquals(
            "manifest must reference the rules file",
            "@xml/data_extraction_rules",
            mergedManifestApplicationAttribute("dataExtractionRules"),
        )

        val parser = context.resources.getXml(R.xml.data_extraction_rules)
        val excluded = mutableMapOf<String, MutableSet<String>>()
        var section = ""
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                when (parser.name) {
                    "cloud-backup", "device-transfer" -> section = parser.name
                    "exclude" ->
                        excluded
                            .getOrPut(section) { mutableSetOf() }
                            .add(parser.getAttributeValue(null, "domain"))
                    "include" -> throw AssertionError("rules must not include anything: $section")
                }
            }
            event = parser.next()
        }
        val all =
            setOf(
                "root",
                "file",
                "database",
                "sharedpref",
                "external",
                "device_root",
                "device_file",
                "device_database",
                "device_sharedpref",
            )
        assertEquals(all, excluded["cloud-backup"])
        assertEquals(all, excluded["device-transfer"])
    }

    @Test
    fun `the merged manifest requests only USE_BIOMETRIC`() {
        val info = context.packageManager.getPackageInfo(packageName, PackageManager.GET_PERMISSIONS)
        val requested = info.requestedPermissions?.toList().orEmpty()
        assertEquals(listOf("android.permission.USE_BIOMETRIC"), requested.sorted())
    }

    @Test
    fun `only the launcher activity is exported`() {
        val flags =
            PackageManager.GET_ACTIVITIES or PackageManager.GET_RECEIVERS or
                PackageManager.GET_SERVICES or PackageManager.GET_PROVIDERS
        val info = context.packageManager.getPackageInfo(packageName, flags)
        val components =
            buildList<ComponentInfo> {
                info.activities?.let(::addAll)
                info.receivers?.let(::addAll)
                info.services?.let(::addAll)
                info.providers?.let(::addAll)
            }
        val exported = components.filter { it.exported }.map { it.name }
        assertEquals(listOf(MainActivity::class.java.name), exported)
    }

    @Test
    fun `predictive back is enabled for the application`() {
        // Opts the app in to the system back gesture's preview animation (A5f); Navigation's pop
        // transition then drives it. Not a security attribute, but pinned so it is not lost.
        assertEquals("true", mergedManifestApplicationAttribute("enableOnBackInvokedCallback"))
    }

    @Test
    fun `the launcher is the only intent filter, so the navigation graph has no deep links`() {
        val document = mergedManifest()
        val filters = document.getElementsByTagName("intent-filter")
        assertEquals("intent filters in the merged manifest", 1, filters.length)
        val actions = (filters.item(0) as Element).getElementsByTagName("action")
        val names = (0 until actions.length).map { (actions.item(it) as Element).getAttributeNS(ANDROID_NS, "name") }
        assertEquals(listOf("android.intent.action.MAIN"), names)
    }

    @Test
    fun `emoji compat initializer is not registered`() {
        // Its default config asks Google Play services for a downloadable emoji font (a cross-app
        // fetch). Emoji are drawn by the system emoji font instead (plan §3.6).
        val registered = mergedManifestMetaDataNames()
        assertTrue(
            "androidx.emoji2.text.EmojiCompatInitializer must be removed from InitializationProvider: $registered",
            "androidx.emoji2.text.EmojiCompatInitializer" !in registered,
        )
    }

    @Test
    fun `main activity window is FLAG_SECURE`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val flags = activity.window.attributes.flags
        assertTrue(
            "FLAG_SECURE must be set on the single activity",
            flags and WindowManager.LayoutParams.FLAG_SECURE != 0,
        )
    }

    private companion object {
        const val ANDROID_NS = "http://schemas.android.com/apk/res/android"
    }
}
