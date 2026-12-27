package dev.imagh.pft.app

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * The app lock is attached to `ProcessLifecycleOwner`, so `lifecycle-process` must be a declared dependency (it
 * was only a runtime one, reached through the startup provider): the lockfile has to list it on the compile
 * classpaths at the version the rest of the lifecycle family uses (plan ED14). Reads `app/gradle.lockfile`,
 * so it runs from the app module directory like the source-scan tests.
 */
class LifecycleProcessDependencyTest {
    private val lock =
        File("gradle.lockfile").also { check(it.isFile) { "run from the app module directory" } }.readLines()

    private fun configurationsOf(module: String): Set<String> =
        lock
            .single { it.startsWith("$module:") }
            .substringAfter('=')
            .split(',')
            .toSet()

    @Test
    fun `lifecycle-process is on the debug and release compile classpaths`() {
        val configurations = configurationsOf("androidx.lifecycle:lifecycle-process")
        assertTrue("debugCompileClasspath" in configurations, "debug compile: $configurations")
        assertTrue("releaseCompileClasspath" in configurations, "release compile: $configurations")
    }

    @Test
    fun `lifecycle-process is at the version of the rest of the lifecycle family`() {
        val version = { module: String ->
            lock.single { it.startsWith("$module:") }.substringAfter("$module:").substringBefore('=')
        }
        assertEquals(
            version("androidx.lifecycle:lifecycle-runtime"),
            version("androidx.lifecycle:lifecycle-process"),
        )
    }
}
