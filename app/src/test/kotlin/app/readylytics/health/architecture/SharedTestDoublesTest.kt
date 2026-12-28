package app.readylytics.health.architecture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Keeps the fakes in `core:testing` out of the app and stops private copies from coming back. */
class SharedTestDoublesTest {
    private val root = sequenceOf(File("."), File("..")).first { File(it, "settings.gradle.kts").exists() }
    private val sharedSources = File(root, "core/testing/src/main")

    private val modules =
        listOf("app", "database-benchmark") +
            listOf("core", "feature").flatMap { group ->
                File(root, group)
                    .listFiles()
                    .orEmpty()
                    .filter { File(it, "build.gradle.kts").isFile }
                    .map { "$group/${it.name}" }
            }

    @Test
    fun `only tests and the benchmark module use core testing`() {
        val violations =
            modules.filter { it != "database-benchmark" }.flatMap { module ->
                File(root, "$module/build.gradle.kts")
                    .readLines()
                    .map(String::trim)
                    .filter { "\":core:testing\"" in it }
                    .filterNot { it.startsWith("testImplementation(") || it.startsWith("androidTestImplementation(") }
                    .map { "$module: $it" }
            }

        assertEquals("Fakes must not reach production code", emptyList<String>(), violations)
    }

    @Test
    fun `core model and core scoring do not use core testing`() {
        // Phase 8 of the hexagonal plan turns these into plain JVM modules, which can't depend on
        // an Android library.
        val violations =
            listOf("core/model", "core/scoring").filter {
                ":core:testing" in File(root, "$it/build.gradle.kts").readText()
            }

        assertEquals(emptyList<String>(), violations)
    }

    @Test
    fun `shared fakes are not declared again elsewhere`() {
        val shared = sharedSources.kotlinFiles().map { it.nameWithoutExtension }.toList()
        assertTrue("Expected fakes in core:testing", shared.isNotEmpty())
        val redeclared = Regex("""\bclass (${shared.joinToString("|")})\b""")
        val violations =
            modules
                .filter { it != "core/testing" }
                .flatMap { File(root, "$it/src").kotlinFiles() }
                .filter { redeclared.containsMatchIn(it.readText()) }
                .map { it.relativeTo(root).path }

        assertEquals("Use the fake from core:testing instead", emptyList<String>(), violations)
    }

    private fun File.kotlinFiles(): Sequence<File> = walkTopDown().filter { it.extension == "kt" }
}
