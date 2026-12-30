package app.readylytics.health.architecture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Keeps the domain modules plain JVM modules, so the compiler rejects Android code in them. */
class DomainModulePurityTest {
    private val root =
        generateSequence(File("").absoluteFile, File::getParentFile)
            .first { File(it, "settings.gradle.kts").exists() }
    private val jvmModules = listOf("core/model", "core/scoring")

    @Test
    fun `domain modules use the JVM conventions and no Android plugin`() {
        jvmModules.forEach { module ->
            val script = File(root, "$module/build.gradle.kts").readText()

            assertTrue("$module must be a JVM module", "readylytics.jvm-library-conventions" in script)
            val androidPlugins =
                listOf("com.android", "libs.plugins.android", "readylytics.android", "readylytics.compose")
                    .filter { it in script }
            assertEquals("$module must not apply Android plugins", emptyList<String>(), androidPlugins)
        }
    }

    @Test
    fun `domain modules depend on no other module than domain modules, tests included`() {
        val allowed = jvmModules.map { ":" + it.replace('/', ':') }
        val violations =
            jvmModules.flatMap { module ->
                Regex("""project\("([^"]+)"\)""")
                    .findAll(File(root, "$module/build.gradle.kts").readText())
                    .map { it.groupValues[1] }
                    .filter { it !in allowed }
                    .map { "$module -> $it" }
            }

        assertEquals("Reach infrastructure through a core:model port", emptyList<String>(), violations)
    }

    @Test
    fun `aggregate coverage reads the output folders of every JVM module`() {
        val declared =
            Regex("""val jvmProjects = setOf\(([^)]*)\)""")
                .find(File(root, "build.gradle.kts").readText())
                ?.groupValues
                ?.get(1)
                .orEmpty()
        val missing = jvmModules.map { ":" + it.replace('/', ':') }.filter { "\"$it\"" !in declared }

        assertEquals("These modules would drop out of the coverage report", emptyList<String>(), missing)
    }
}
