package app.readylytics.health.architecture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * JaCoCo passes a package rule that matches no classes, so a floor left behind by a package or
 * build-output rename silently stops checking anything. These tests make that a failure.
 */
class CoverageGateOwnershipTest {
    private val root = sequenceOf(File("."), File("..")).first { File(it, "settings.gradle.kts").exists() }

    /** Build file to the modules whose sources its package floors cover. */
    private val gatedModules =
        mapOf(
            "build.gradle.kts" to listOf("app", "core/scoring"),
            "core/database/build.gradle.kts" to listOf("core/database"),
            "core/healthconnect/build.gradle.kts" to listOf("core/healthconnect"),
            "core/scoring/build.gradle.kts" to listOf("core/scoring"),
        )

    @Test
    fun `coverage floors name packages that exist`() {
        gatedModules.forEach { (buildFile, modules) ->
            val packages = coveragePackages(File(root, buildFile).readText())
            assertTrue("$buildFile should declare a package coverage floor", packages.isNotEmpty())
            packages.forEach { name ->
                val hasSources =
                    modules.any { module ->
                        val directory = File(root, "$module/src/main/kotlin/${name.replace('.', '/')}")
                        directory.listFiles { file -> file.extension == "kt" }.orEmpty().isNotEmpty()
                    }
                assertTrue("$buildFile has a coverage floor for $name, which has no sources", hasSources)
            }
        }
    }

    @Test
    fun `coverage floors read the built-in Kotlin compiler output`() {
        val stale = gatedModules.keys.filter { "tmp/kotlin-classes" in File(root, it).readText() }

        assertEquals("These build files read a class directory that is no longer written", emptyList<String>(), stale)
    }

    @Test
    fun `CI enforces every module coverage floor`() {
        val workflow = File(root, ".github/workflows/ci.yml").readText()
        val missing =
            gatedModules.keys
                .filter { it != "build.gradle.kts" }
                .map { ":${it.removeSuffix("/build.gradle.kts").replace('/', ':')}:jacocoCoverageVerification" }
                .filterNot { it in workflow }

        assertEquals("ci.yml should run these coverage gates", emptyList<String>(), missing)
    }

    private fun coveragePackages(buildScript: String): List<String> =
        Regex("""includes = listOf\(([^)]*)\)""")
            .findAll(buildScript)
            .flatMap { list -> Regex(""""([^"]+)"""").findAll(list.groupValues[1]).map { it.groupValues[1] } }
            .toList()
}
