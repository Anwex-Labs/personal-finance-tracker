package dev.imagh.pft.app.di

import dev.imagh.pft.app.testing.SourceScan
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.io.File

/**
 * No test builds an [AppContainer] with the default `attachLock` (plan ED14 and HD5, digest `testing.md`). The default
 * registers the real app lock on the process-wide `ProcessLifecycleOwner`, an observer that outlives the test; once
 * unlocked it starts the recurring catch-up, which writes to a database a later test has closed: the known hang. Every
 * test passes its own `attachLock` (a no-op, or one that captures the lock), and this scan fails a test source that
 * forgets.
 *
 * It is a syntactic scan with the limits listed on [SourceScan]: it reads the balanced parentheses of each
 * `AppContainer(` call and wants the word `attachLock` in them, and it refuses `AppContainer.forApp(` outright.
 */
class ContainerLockScanTest {
    /** The 1-based lines of container constructions in [source] that do not pass `attachLock`, and of `forApp`. */
    private fun offences(source: String): List<Int> {
        val code = SourceScan.stripComments(source)
        val forApp = Regex("""\bAppContainer\s*\.\s*forApp\s*\(""").findAll(code).map { it.range.first }
        val constructed =
            Regex("""(?<![\w.])AppContainer\s*\(""").findAll(code).map { it.range.first to code.balancedCall(it) }
        val without = constructed.filter { (_, call) -> "attachLock" !in call }.map { it.first }
        return (forApp + without).map { index -> code.take(index).count { it == '\n' } + 1 }.sorted().toList()
    }

    /** The text from the opening parenthesis of [open] to its match (or the end of the source if unbalanced). */
    private fun String.balancedCall(open: MatchResult): String {
        val start = open.range.last
        var depth = 0
        for (i in start until length) {
            when (this[i]) {
                '(' -> depth++
                ')' -> if (--depth == 0) return substring(start, i + 1)
            }
        }
        return substring(start)
    }

    @Test
    fun `the scan flags a container built without attachLock, on one line or several, and forApp`() {
        val fixture =
            """
            val a = AppContainer({ ready })
            val b =
                AppContainer(
                    { slow() },
                    baseClock,
                )
            val c = AppContainer.forApp(context)
            val d = AppContainer({ ready }, attachLock = {})
            val e =
                AppContainer(
                    openDatabase = { x() },
                    attachLock = { attached += it },
                )
            // AppContainer({ in a comment })
            """.trimIndent()
        assertEquals(listOf(1, 3, 7), offences(fixture))
    }

    @Test
    fun `every test source passes attachLock to the containers it builds`() {
        val roots = listOf("src/test", "src/testDebug", "src/testRelease").map(::File).filter { it.isDirectory }
        val found =
            // This file's own fixture strings contain the patterns, so it is not scanned.
            SourceScan.kotlinFiles(roots).filter { it.name != "ContainerLockScanTest.kt" }.flatMap { file ->
                offences(file.readText()).map { line -> "${file.path}:$line" }
            }
        assertEquals(emptyList<String>(), found)
    }
}
