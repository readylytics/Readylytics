package app.readylytics.health.docs

import app.readylytics.health.core.model.data.preferences.SettingsDefaults
import org.junit.Test
import kotlin.test.assertTrue

/** Same contract as [DocumentationDriftTest], for the resting HR measuring window. */
class RestingHrWindowDocumentationDriftTest {
    private val aboutMd = readRepoFile("ABOUT.md")
    private val publicAboutMd = readRepoFile("docs/about.md")
    private val aboutStringsXml = readRepoFile("feature/about/src/main/res/values/strings.xml")
    private val customizationMd = readRepoFile("docs/customization.md")
    private val dataFlowMd = readRepoFile("internal-docs/DATA_FLOW.md")

    @Test
    fun `resting HR window default matches the docs and strings`() {
        val before = SettingsDefaults.RESTING_HR_WINDOW_BEFORE_MINUTES
        val after = SettingsDefaults.RESTING_HR_WINDOW_AFTER_MINUTES
        val sentence = "$before minutes before to $after minutes after waking"

        assertTrue(aboutMd.contains(sentence), "expected ABOUT.md to say \"$sentence\"")
        assertTrue(publicAboutMd.contains(sentence), "expected docs/about.md to say \"$sentence\"")
        assertTrue(normalizeWhitespace(aboutStringsXml).contains(sentence), "expected the About strings to say it")
        assertTrue(
            customizationMd.contains("default $before; after") && customizationMd.contains("default $after)"),
            "expected docs/customization.md to name the default window",
        )
        assertTrue(dataFlowMd.contains("default $before min before to $after min after waking"))
    }
}
