package dev.imagh.pft.app

import android.content.ComponentName
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.ComponentInfo
import android.content.pm.PackageManager
import android.view.WindowManager
import androidx.test.core.app.ApplicationProvider
import dev.imagh.pft.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
 * USE_BIOMETRIC (the app lock's prompt, slice H plan HD3), nothing exported except the launcher, FLAG_SECURE on
 * the app's activity, and quick add's own task (HD17). Runs against the real merged manifest through Robolectric
 * (JUnit 4 runner, executed on the JUnit Vintage engine).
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
    fun `quick add is not exported, and runs alone in its own task, left out of recents`() {
        val packages = context.packageManager
        val quickAdd = packages.getActivityInfo(ComponentName(context, QuickAddActivity::class.java), 0)
        val launcher = packages.getActivityInfo(ComponentName(context, MainActivity::class.java), 0)

        assertFalse("quick add must not be exported", quickAdd.exported)
        // Its own task: a shortcut start clears the task it lands in, which must never be the app's.
        assertEquals("$packageName.quickadd", quickAdd.taskAffinity)
        assertEquals(packageName, launcher.taskAffinity)
        // Its affinity holds however it is started, so it can never be stacked onto the app's task.
        assertEquals(ActivityInfo.LAUNCH_SINGLE_TASK, quickAdd.launchMode)
        assertTrue(
            "quick add must be left out of recents",
            quickAdd.flags and ActivityInfo.FLAG_EXCLUDE_FROM_RECENTS != 0,
        )
    }

    @Test
    fun `the launcher's one static shortcut opens quick add in this app and carries nothing`() {
        val packages = context.packageManager
        val launcher =
            packages.getActivityInfo(ComponentName(context, MainActivity::class.java), PackageManager.GET_META_DATA)
        val resource = launcher.metaData?.getInt("android.app.shortcuts") ?: 0
        assertTrue("MainActivity must declare the static shortcuts", resource != 0)

        // Every element of the file with its android: attributes, in order.
        val elements = mutableListOf<Pair<String, Map<String, String>>>()
        val parser = context.resources.getXml(resource)
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                val attributes =
                    (0 until parser.attributeCount).associate {
                        parser.getAttributeName(it) to parser.getAttributeValue(it)
                    }
                elements += parser.name to attributes
            }
            event = parser.next()
        }
        // No extra, no category and no second shortcut.
        assertEquals(listOf("shortcuts", "shortcut", "intent"), elements.map { it.first })
        val (shortcut, intent) = elements.drop(1).map { it.second }
        assertEquals("add_transaction", shortcut["shortcutId"])
        assertEquals(setOf("action", "targetPackage", "targetClass"), intent.keys)
        assertEquals("android.intent.action.VIEW", intent["action"])
        // A resource file takes no manifest placeholder, so the package is written out: it must be this variant's.
        assertEquals(packageName, intent["targetPackage"])
        val target = ComponentName(checkNotNull(intent["targetPackage"]), checkNotNull(intent["targetClass"]))
        val resolved = packages.getActivityInfo(target, 0)
        assertEquals(QuickAddActivity::class.java.name, resolved.name)
        assertFalse("the shortcut must not need an exported activity", resolved.exported)
        assertEquals("Add transaction", context.getString(shortcut.resourceId("shortcutShortLabel")))
        assertTrue("the shortcut has an icon", context.getDrawable(shortcut.resourceId("icon")) != null)
    }

    /** A compiled resource reference, which the parser reads as "@" and the id. */
    private fun Map<String, String>.resourceId(name: String): Int = getValue(name).removePrefix("@").toInt()

    @Test
    fun `no activity asks to be shown over the phone's own lock screen`() {
        val activities = mergedManifest().getElementsByTagName("activity")
        val elements = (0 until activities.length).map { activities.item(it) as Element }
        val names = elements.map { it.getAttributeNS(ANDROID_NS, "name") }
        assertTrue("the check must see quick add: $names", QuickAddActivity::class.java.name in names)
        for (attribute in listOf("showWhenLocked", "showOnLockScreen", "turnScreenOn")) {
            assertEquals(attribute, emptyList<String>(), elements.filter { it.hasAttributeNS(ANDROID_NS, attribute) })
        }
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
            "FLAG_SECURE must be set on the app's activity",
            flags and WindowManager.LayoutParams.FLAG_SECURE != 0,
        )
    }

    private companion object {
        const val ANDROID_NS = "http://schemas.android.com/apk/res/android"
    }
}
