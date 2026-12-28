package app.readylytics.health.architecture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * A push to `main` publishes to Google Play unless every changed file matches `paths-ignore` in
 * release.yml. A pattern that is too broad would silently hold back an app change.
 */
class ReleasePathFilterTest {
    private val root = sequenceOf(File("."), File("..")).first { File(it, "settings.gradle.kts").exists() }

    /** Modules that never end up in the release bundle. */
    private val unshippedModules = setOf("benchmark", "database-benchmark", "core/testing")

    private val modules =
        Regex("""include\(":([^"]+)"\)""")
            .findAll(File(root, "settings.gradle.kts").readText())
            .map { it.groupValues[1].replace(':', '/') }
            .toList()

    private val ignored: List<Regex> =
        File(root, ".github/workflows/release.yml")
            .readText()
            .substringAfter("paths-ignore:")
            .substringBefore("permissions:")
            .let { block -> Regex("""- "([^"]+)"""").findAll(block) }
            .map { globToRegex(it.groupValues[1]) }
            .toList()

    @Test
    fun `changes that reach the release bundle trigger a release`() {
        val shipped =
            (modules - unshippedModules).flatMap { module ->
                listOf("main", "release", "releaseStubs").flatMap { files("$module/src/$it") } +
                    "$module/build.gradle.kts"
            }
        val shared = listOf("build.gradle.kts", "settings.gradle.kts", "gradle.properties", "gradle/libs.versions.toml")

        assertTrue("Expected to find the app sources", shipped.any { it.startsWith("app/src/main/") })
        assertEquals(
            "release.yml ignores files that ship in the app",
            emptyList<String>(),
            (shipped + shared).filter(::isIgnored),
        )
    }

    @Test
    fun `changes to tests and unshipped modules do not trigger a release`() {
        val testSources = modules.flatMap { files("$it/src/test") + files("$it/src/androidTest") }
        val unshipped = unshippedModules.flatMap { files("$it/src") + "$it/build.gradle.kts" }

        assertTrue("Expected to find test sources", testSources.isNotEmpty())
        assertEquals(
            "These files can't change the app but would publish a release",
            emptyList<String>(),
            (testSources + unshipped).filterNot(::isIgnored),
        )
    }

    private fun isIgnored(path: String): Boolean = ignored.any { it.matches(path) }

    private fun files(directory: String): List<String> =
        File(root, directory)
            .walkTopDown()
            .filter(File::isFile)
            .map { it.relativeTo(root).path.replace('\\', '/') }
            .toList()

    /** GitHub's path filter syntax: `*` stays within one directory, `**` crosses directories. */
    private fun globToRegex(glob: String): Regex =
        Regex("""\*\*/|\*\*|\*|[^*]+""")
            .findAll(glob)
            .joinToString("") { token ->
                when (token.value) {
                    "**/" -> "(?:.*/)?"
                    "**" -> ".*"
                    "*" -> "[^/]*"
                    else -> Regex.escape(token.value)
                }
            }.toRegex()
}
